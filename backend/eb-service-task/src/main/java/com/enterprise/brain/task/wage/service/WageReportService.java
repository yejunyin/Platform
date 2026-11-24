package com.enterprise.brain.task.wage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.dto.WageReportRowVO;
import com.enterprise.brain.task.wage.dto.WageStaffVO;
import com.enterprise.brain.task.wage.entity.WageGroup;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.entity.WageReportDone;
import com.enterprise.brain.task.wage.mapper.WageGroupMapper;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.enterprise.brain.task.wage.mapper.WageReportDoneMapper;
import com.enterprise.brain.task.wage.mapper.WageStaffExtMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 生产汇报单相关业务服务（一键报工等）
 */
@Slf4j
@Service
public class WageReportService {

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    @Resource
    private KingdeeWageService kingdeeWageService;
    @Resource
    private WagePriceService priceService;
    @Resource
    private WageGroupMapper groupMapper;
    @Resource
    private WageStaffExtMapper staffExtMapper;
    @Resource
    private WagePayStatMapper payStatMapper;
    @Resource
    private WageReportDoneMapper reportDoneMapper;

    /**
     * 一键报工（新方案）：
     * 1. 查金蝶 PRD_MORPT 汇报单明细（物料编码 + 数量 + 车间）
     * 2. 每条物料按 materialCode 匹配工序名（从 wage_price 取，如果没配则归为"未指定工序"）
     * 3. 按工序名匹配 wage_group（defaultProcess）→ 拿到小组 + 组员
     * 4. 组员拆分生成计件复核 paystat 记录 —— **不参与工价计算，单价/金额字段全部置空**
     * 5. 单价由复核时根据物料编码动态匹配带出
     *
     * @param billNo   汇报单编号
     * @param operator 操作人
     * @return 生成的 paystat 行数
     */
    @Transactional(rollbackFor = Exception.class)
    public int reportDone(String billNo, String operator) {
        if (billNo == null || billNo.trim().isEmpty()) {
            throw new BusinessException("汇报单编号不能为空");
        }
        if (operator == null || operator.isEmpty()) operator = "系统";

        // ===== Step 0: 幂等检查 =====
        Long exist = reportDoneMapper.selectCount(
                new LambdaQueryWrapper<WageReportDone>().eq(WageReportDone::getBillNo, billNo));
        if (exist != null && exist > 0) {
            throw new BusinessException("汇报单 " + billNo + " 已报工，请勿重复提交");
        }

        // ===== Step 1: 查金蝶汇报单 =====
        List<WageReportRowVO> rows = kingdeeWageService.queryReportByBillNo(billNo);
        if (rows.isEmpty()) {
            throw new BusinessException("金蝶未查询到汇报单：" + billNo);
        }
        log.info("[一键报工] 汇报单 {} 明细 {} 条: materialCode+qty+workshop", billNo, rows.size());

        // ===== Step 2: 每条物料按 materialCode 匹配工序名（用于后续匹配小组） =====
        // 不查单价，单价在复核环节动态匹配
        Map<String, List<WageReportRowVO>> byProcess = new HashMap<>();
        for (WageReportRowVO row : rows) {
            String proc = priceService.matchProcessName(row.getMaterialCode());
            if (proc == null || proc.isEmpty()) {
                proc = "未指定工序";
            }
            byProcess.computeIfAbsent(proc, k -> new ArrayList<>()).add(row);
        }

        if (byProcess.isEmpty()) {
            throw new BusinessException("汇报单明细为空，无法生成计件复核记录");
        }

        // ===== Step 3: 按工序名匹配小组 → 取组员 → 生成 paystat =====
        LocalDateTime now = LocalDateTime.now();
        String month = now.format(MONTH_FMT);
        List<WagePayStat> toInsert = new ArrayList<>();

        for (Map.Entry<String, List<WageReportRowVO>> entry : byProcess.entrySet()) {
            String processName = entry.getKey();
            List<WageReportRowVO> items = entry.getValue();

            // 3.1 按工序名找小组（defaultProcess 匹配）
            LambdaQueryWrapper<WageGroup> gw = new LambdaQueryWrapper<WageGroup>()
                    .eq(WageGroup::getDefaultProcess, processName)
                    .eq(WageGroup::getDeleted, 0);
            List<WageGroup> matchedGroups = groupMapper.selectList(gw);
            if (matchedGroups.isEmpty()) {
                // 兜底：没配工序的小组也能用
                gw = new LambdaQueryWrapper<WageGroup>()
                        .eq(WageGroup::getDeleted, 0)
                        .isNull(WageGroup::getDefaultProcess);
                matchedGroups = groupMapper.selectList(gw);
            }
            if (matchedGroups.isEmpty()) {
                log.warn("[一键报工] 工序「{}」无对应人员小组，跳过 {} 条", processName, items.size());
                continue;
            }
            WageGroup group = matchedGroups.get(0);

            // 3.2 取在职组员
            List<WageStaffVO> members = staffExtMapper.selectActiveMembers(group.getId());
            if (members.isEmpty()) {
                log.warn("[一键报工] 小组 {}({}) 无在职成员，跳过", group.getGroupName(), group.getId());
                continue;
            }

            // 3.3 计算系数和（用于分摊比例记录，但不参与金额计算）
            BigDecimal coefSum = BigDecimal.ZERO;
            for (WageStaffVO m : members) {
                if (m.getCoef() != null) coefSum = coefSum.add(m.getCoef());
            }
            if (coefSum.signum() <= 0) {
                log.warn("[一键报工] 小组 {}({}) 成员系数和为 0，跳过", group.getGroupName(), group.getId());
                continue;
            }

            // 3.4 生成 paystat 行 = 组员数 × 明细行数（每个组员摊一条明细）
            // 注意：**不计算任何工价/金额**，这些字段在复核时动态带出
            for (WageStaffVO mem : members) {
                BigDecimal coef = mem.getCoef() == null ? BigDecimal.ZERO : mem.getCoef();
                BigDecimal ratio = coef.divide(coefSum, 4, RoundingMode.HALF_UP);

                for (WageReportRowVO row : items) {
                    WagePayStat ps = new WagePayStat();
                    ps.setWageMonth(month);
                    ps.setTaskNo(billNo);                  // 汇报单编号作为 taskNo 存
                    ps.setGroupId(group.getId());
                    ps.setGroupName(group.getGroupName());
                    ps.setStaffName(mem.getRealName());
                    ps.setStaffNo(mem.getUsername());
                    ps.setJobType(mem.getJobType());
                    ps.setUnit(row.getUnitName());
                    ps.setWorkPrice(null);                  // 不预填工价
                    ps.setQty(row.getReportQty());
                    ps.setAmount(null);                     // 不预填个人金额
                    ps.setStartTime(now);
                    ps.setProcessName(processName);
                    ps.setMaterialCode(row.getMaterialCode());
                    ps.setSubMaterialName(row.getMaterialName());
                    ps.setSubQty(row.getReportQty());
                    ps.setSubPrice(null);                   // 不预填子项单价
                    ps.setDetailAmount(null);               // 不预填明细金额
                    ps.setGroupAmount(null);                // 不预填组级金额
                    ps.setCoef(coef);
                    ps.setShareRatio(ratio);
                    ps.setEntryUser(operator);
                    ps.setRemark("一键报工 from " + billNo);
                    toInsert.add(ps);
                }
            }
            log.info("[一键报工] [OK] 工序={} 小组={}({}) 成员={}人 生成={}行（不含工价计算）",
                    processName, group.getGroupName(), group.getId(), members.size(),
                    members.size() * items.size());
        }

        // ===== Step 4: 批量插入 paystat =====
        for (WagePayStat ps : toInsert) {
            payStatMapper.insert(ps);
        }

        // ===== Step 5: 记录已报工（幂等落库，在同一个事务里） =====
        WageReportDone done = new WageReportDone();
        done.setBillNo(billNo);
        done.setPaystatCount(toInsert.size());
        done.setOperator(operator);
        done.setRemark("物料" + rows.size() + "条 → paystat" + toInsert.size() + "条（无工价，复核时带出）");
        reportDoneMapper.insert(done);

        log.info("[一键报工] 汇报单 {} 完成：生成 {} 条 paystat（待复核带出单价）", billNo, toInsert.size());
        return toInsert.size();
    }
}
