package com.enterprise.brain.task.wage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.dto.WageReportRowVO;
import com.enterprise.brain.task.wage.dto.WageStaffVO;
import com.enterprise.brain.task.wage.entity.WageGroup;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.entity.WagePrice;
import com.enterprise.brain.task.wage.entity.WageReportDone;
import com.enterprise.brain.task.wage.mapper.WageGroupMapper;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.enterprise.brain.task.wage.mapper.WagePriceMapper;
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
     * 一键报工（新方案：完全基于汇报单 → 物料 → 单价 → 小组 → 计件复核）
     *
     * 1. 查金蝶 PRD_MORPT 汇报单明细（物料编码 + 数量 + 车间）
     * 2. 每条物料按 materialCode 匹配单价工序资料 → 拿到单价 & 工序名
     * 3. 按工序名匹配 wage_group（defaultProcess）→ 拿到小组 + 组员
     * 4. 组员按系数分摊，生成计件复核 paystat 记录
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

        // ===== Step 2: 每条按物料匹配单价 =====
        // 同时按 工序名 分组 —— 相同工序的条目合并算 groupAmount
        Map<String, List<WageReportRowVO>> byProcess = new HashMap<>();
        List<String> noPriceMaterials = new ArrayList<>();

        for (WageReportRowVO row : rows) {
            WagePrice price = priceService.matchPrice(row.getMaterialCode(), null);
            if (price == null) {
                noPriceMaterials.add(row.getMaterialCode());
                log.warn("[一键报工] 物料 {} 未匹配到单价工序资料，跳过", row.getMaterialCode());
                continue;
            }
            // 工序名 = wage_price.processName（单价里维护的工序）；没填就用物料分组
            String proc = price.getProcessName() == null || price.getProcessName().isEmpty()
                    ? "未指定工序" : price.getProcessName();
            byProcess.computeIfAbsent(proc, k -> new ArrayList<>()).add(row);
        }

        if (byProcess.isEmpty()) {
            throw new BusinessException("所有物料均未匹配到单价工序资料，请先维护单价");
        }
        if (!noPriceMaterials.isEmpty()) {
            log.warn("[一键报工] 以下物料未匹配单价被跳过: {}", noPriceMaterials);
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
                // 兜底：没配工序的小组也能用（price.processName 没填时）
                gw = new LambdaQueryWrapper<WageGroup>()
                        .eq(WageGroup::getDeleted, 0)
                        .isNull(WageGroup::getDefaultProcess);
                matchedGroups = groupMapper.selectList(gw);
            }
            if (matchedGroups.isEmpty()) {
                log.warn("[一键报工] 工序「{}」无对应人员小组，跳过 {} 条", processName, items.size());
                continue;
            }
            // 取第一个匹配的小组（工序名是唯一匹配键）
            WageGroup group = matchedGroups.get(0);

            // 3.2 取在职组员
            List<WageStaffVO> members = staffExtMapper.selectActiveMembers(group.getId());
            if (members.isEmpty()) {
                log.warn("[一键报工] 小组 {}({}) 无在职成员，跳过", group.getGroupName(), group.getId());
                continue;
            }

            // 3.3 计算系数和
            BigDecimal coefSum = BigDecimal.ZERO;
            for (WageStaffVO m : members) {
                if (m.getCoef() != null) coefSum = coefSum.add(m.getCoef());
            }
            if (coefSum.signum() <= 0) {
                log.warn("[一键报工] 小组 {}({}) 成员系数和为 0，跳过", group.getGroupName(), group.getId());
                continue;
            }

            // 3.4 组级金额 = Σ(数量 × 单价)
            BigDecimal groupAmount = BigDecimal.ZERO;
            List<ItemCalc> calcs = new ArrayList<>();
            for (WageReportRowVO row : items) {
                WagePrice price = priceService.matchPrice(row.getMaterialCode(), null);
                BigDecimal subPrice = price.getUnitPrice().setScale(4, RoundingMode.HALF_UP);
                BigDecimal qty = row.getReportQty() == null ? BigDecimal.ZERO : row.getReportQty();
                BigDecimal detailAmount = qty.multiply(subPrice).setScale(2, RoundingMode.HALF_UP);
                groupAmount = groupAmount.add(detailAmount);
                calcs.add(new ItemCalc(row, subPrice, detailAmount));
            }

            // 3.5 生成 paystat 行 = 组员数 × 明细行数（每个组员摊一条明细）
            for (WageStaffVO mem : members) {
                BigDecimal coef = mem.getCoef() == null ? BigDecimal.ZERO : mem.getCoef();
                BigDecimal ratio = coef.divide(coefSum, 4, RoundingMode.HALF_UP);
                BigDecimal personalAmount = groupAmount.multiply(ratio).setScale(2, RoundingMode.HALF_UP);

                for (ItemCalc c : calcs) {
                    WagePayStat ps = new WagePayStat();
                    ps.setWageMonth(month);
                    ps.setTaskNo(billNo);                  // 汇报单编号作为 taskNo 存
                    ps.setGroupId(group.getId());
                    ps.setGroupName(group.getGroupName());
                    ps.setStaffName(mem.getRealName());
                    ps.setStaffNo(mem.getUsername());
                    ps.setJobType(mem.getJobType());
                    ps.setUnit(c.row.getUnitName());
                    ps.setWorkPrice(c.price);
                    ps.setQty(c.row.getReportQty());
                    ps.setAmount(personalAmount);
                    ps.setStartTime(now);
                    ps.setProcessName(processName);
                    ps.setMaterialCode(c.row.getMaterialCode());
                    ps.setSubMaterialName(c.row.getMaterialName());
                    ps.setSubQty(c.row.getReportQty());
                    ps.setSubPrice(c.price);
                    ps.setDetailAmount(c.detailAmount);
                    ps.setGroupAmount(groupAmount);
                    ps.setCoef(coef);
                    ps.setShareRatio(ratio);
                    ps.setEntryUser(operator);
                    ps.setRemark("一键报工 from " + billNo);
                    toInsert.add(ps);
                }
            }
            log.info("[一键报工] [OK] 工序={} 小组={}({}) 成员={}人 groupAmount={} 生成={}行",
                    processName, group.getGroupName(), group.getId(), members.size(),
                    groupAmount, members.size() * calcs.size());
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
        done.setRemark("物料" + rows.size() + "条 → paystat" + toInsert.size() + "条");
        reportDoneMapper.insert(done);

        log.info("[一键报工] 汇报单 {} 完成：生成 {} 条 paystat", billNo, toInsert.size());
        return toInsert.size();
    }

    private record ItemCalc(WageReportRowVO row, BigDecimal price, BigDecimal detailAmount) {}
}
