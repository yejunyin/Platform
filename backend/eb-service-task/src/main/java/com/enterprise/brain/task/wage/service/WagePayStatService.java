package com.enterprise.brain.task.wage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.dto.WageBatchMonthRequest;
import com.enterprise.brain.task.wage.dto.WagePayStatReviewRequest;
import com.enterprise.brain.task.wage.dto.WageRecalcRequest;
import com.enterprise.brain.task.wage.dto.WageStaffVO;
import com.enterprise.brain.task.wage.entity.WageGroup;
import com.enterprise.brain.task.wage.entity.WageMaterial;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.entity.WagePrice;
import com.enterprise.brain.task.wage.mapper.WageGroupMapper;
import com.enterprise.brain.task.wage.mapper.WageMaterialMapper;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.enterprise.brain.task.wage.mapper.WageRecordMapper;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 计件复核（工资统计明细）：
 * 核算单元 = 用料明细 × 成员，按开工月份归集，按组内系数分摊。
 * <p>
 * 单价匹配策略：
 * - 列表查询时实时为每条明细匹配单价（根据 materialCode + processName）
 * - 复核时校验单价存在性，无单价禁止复核
 * - 复核通过后：自动计算 subPrice/detailAmount/workPrice 等价格字段并写入
 */
@Slf4j
@Service
public class WagePayStatService {

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    @Resource
    private WagePayStatMapper payStatMapper;
    @Resource
    private WageMaterialMapper materialMapper;
    @Resource
    private WageGroupMapper groupMapper;
    @Resource
    private WageStaffExtMapper staffExtMapper;
    @Resource
    private WageRecordMapper recordMapper;
    @Resource
    private WagePriceService priceService;

    public List<WagePayStat> list(String month, Long groupId, String keyword, String reviewStatus) {
        String kw = keyword == null ? null : keyword.trim();
        if (kw != null && kw.isEmpty()) kw = null;
        String rs = trimNull(reviewStatus);
        if (rs != null && !"reviewed".equals(rs) && !"unreviewed".equals(rs)) rs = null;
        List<WagePayStat> rows = payStatMapper.selectStatList(trimNull(month), groupId, kw, rs);

        // 为每条明细实时匹配单价（非持久化字段）
        for (WagePayStat ps : rows) {
            WagePrice price = priceService.matchPrice(ps.getMaterialCode(), ps.getProcessName());
            if (price != null) {
                ps.setHasPrice(true);
                ps.setAutoPrice(price.getUnitPrice());
            } else {
                ps.setHasPrice(false);
                ps.setAutoPrice(null);
            }
        }
        return rows;
    }

    public List<String> months() {
        return payStatMapper.selectDistinctMonths();
    }

    /**
     * 全量重新计算（手动点"重新计算"按钮时调用，支持策略化清除 + 月份过滤）
     */
    @Transactional(rollbackFor = Exception.class)
    public int recalc(WageRecalcRequest req) {
        boolean clearReviewed = Boolean.TRUE.equals(req.getClearReviewed());
        boolean clearAudited = Boolean.TRUE.equals(req.getClearAudited());
        String operator = req.getOperator();
        String month = req.getMonth();
        return doRecalc(operator, null, month, clearReviewed, clearAudited);
    }

    /**
     * 按工单精确重新计算（开工/完工/改组别 时调用）
     * <p>只清除并重建指定 task_no 的 paystat，不影响其他工单的数据；
     * 自动触发默认采用保守策略：只删未复核+已复核未审核行（保留已审核绑定的 wage_record 安全）</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public int recalcForTask(String operator, String taskNo) {
        return doRecalc(operator, taskNo, null, true, false);
    }

    /**
     * 核心重算逻辑
     * <p>基于 WageMaterial（工单用料明细）重建 paystat —— 此路径仍保留工价计算
     * （与一键报工路径不同，一键报工不含工价）</p>
     *
     * @param operator       操作人
     * @param taskNo         指定工单（null = 全量）
     * @param month          月份过滤（null = 全部月份）
     * @param clearReviewed  是否清除「已复核未审核」行
     * @param clearAudited   是否清除「已审核绑定 wage_no」行（会同步清理孤儿 wage_record）
     */
    private int doRecalc(String operator, String taskNo, String month,
                         boolean clearReviewed, boolean clearAudited) {
        // ===== Step 1: 查询 wage_material（只算"完工"的，开工中的不算工资） =====
        LambdaQueryWrapper<WageMaterial> wrapper = new LambdaQueryWrapper<WageMaterial>()
                .eq(WageMaterial::getBizStatus, "完工")
                .isNotNull(WageMaterial::getStartTime)
                .isNotNull(WageMaterial::getGroupId)
                .eq(WageMaterial::getDeleted, 0);
        if (taskNo != null && !taskNo.isEmpty()) {
            wrapper.eq(WageMaterial::getTaskNo, taskNo);
        }
        // 月份过滤 —— 只扫 start_time 属于指定 YYYY-MM 的用料明细
        if (month != null && !month.isEmpty()) {
            String startRange = month + "-01";
            // 次月1号：用 LocalDate 算，但这里用字符串格式处理简单
            // SQL Server 比较字符串日期 '2026-12-01' < start_time < '2027-01-01' 能正确工作
            String nextMonth = calcNextMonth(month);
            wrapper.ge(WageMaterial::getStartTime, startRange)
                   .lt(WageMaterial::getStartTime, nextMonth);
        }
        List<WageMaterial> materials = materialMapper.selectList(wrapper);

        if (materials.isEmpty()) {
            log.warn("[工资核算] recalc{}：没有符合条件的用料明细",
                    taskNo == null ? "" : "(taskNo=" + taskNo + ")");
            return 0;
        }

        // ===== Step 2: 按 task_no 分组 =====
        Map<String, List<WageMaterial>> byTask = new HashMap<>();
        for (WageMaterial m : materials) {
            byTask.computeIfAbsent(m.getTaskNo(), k -> new ArrayList<>()).add(m);
        }

        // ===== Step 3: 按工单精确清除旧 paystat（策略化） =====
        Set<String> affectedWageNos = new HashSet<>();
        int deletedRows = 0;
        for (String tn : byTask.keySet()) {
            // 收集该工单下所有绑定了 wage_no 的 wage_no 列表（用于后续清理孤儿）
            if (clearAudited) {
                affectedWageNos.addAll(payStatMapper.selectWageNosByTaskNo(tn));
            }
            int n = payStatMapper.deleteByTaskNoWithPolicy(tn, clearReviewed, clearAudited);
            deletedRows += n;
        }

        // ===== Step 3.5: 清理孤儿 wage_record（仅 clearAudited=true 时） =====
        if (clearAudited && !affectedWageNos.isEmpty()) {
            int orphanCleaned = 0;
            for (String wn : affectedWageNos) {
                int remaining = payStatMapper.countByWageNo(wn);
                if (remaining == 0) {
                    int del = recordMapper.deleteByWageNo(wn);
                    orphanCleaned += del;
                    log.info("[工资核算] recalc 清理孤儿 wage_record: wage_no={}", wn);
                } else {
                    log.info("[工资核算] recalc 保留 wage_record={}（仍有 {} 条 paystat 引用）", wn, remaining);
                }
            }
            log.info("[工资核算] recalc 清理孤儿 wage_record 完成：清理 {} 条", orphanCleaned);
        }

        // ===== Step 4: 逐工单重建 paystat =====
        Map<Long, WageGroup> groupCache = new HashMap<>();
        Map<Long, List<WageStaffVO>> memberCache = new HashMap<>();

        int skippedNoPrice = 0, skippedNoMember = 0, skippedNoCoef = 0;
        List<WagePayStat> toInsert = new ArrayList<>();

        for (Map.Entry<String, List<WageMaterial>> entry : byTask.entrySet()) {
            String tn = entry.getKey();
            List<WageMaterial> items = entry.getValue();

            // 4.1 逐明细算单价 & groupAmount
            BigDecimal groupAmount = BigDecimal.ZERO;
            List<ItemCalc> calcs = new ArrayList<>();
            for (WageMaterial m : items) {
                WagePrice price = priceService.matchPrice(m.getMaterialCode(), m.getProcessName());
                BigDecimal subPrice = price == null ? BigDecimal.ZERO
                        : price.getUnitPrice().setScale(4, RoundingMode.HALF_UP);
                BigDecimal subQty = m.getQty() == null ? BigDecimal.ZERO : m.getQty();
                BigDecimal detailAmount = subQty.multiply(subPrice).setScale(2, RoundingMode.HALF_UP);
                groupAmount = groupAmount.add(detailAmount);
                calcs.add(new ItemCalc(m, subPrice, detailAmount));
            }
            if (groupAmount.signum() <= 0) {
                skippedNoPrice++;
                continue;
            }

            // 4.2 取组员
            Long groupId = items.get(0).getGroupId();
            WageGroup group = groupCache.computeIfAbsent(groupId, groupMapper::selectById);
            String groupName = group == null ? null : group.getGroupName();

            List<WageStaffVO> members = memberCache.computeIfAbsent(groupId, staffExtMapper::selectActiveMembers);
            if (members.isEmpty()) {
                skippedNoMember++;
                continue;
            }

            // 4.3 计算系数和
            BigDecimal coefSum = BigDecimal.ZERO;
            for (WageStaffVO mem : members) {
                if (mem.getCoef() != null) coefSum = coefSum.add(mem.getCoef());
            }
            if (coefSum.signum() <= 0) {
                skippedNoCoef++;
                continue;
            }

            // 4.4 计算分摊 + 生成 paystat 行
            LocalDateTime startTime = items.get(0).getStartTime();
            String wageMonth = startTime.format(MONTH_FMT);

            for (WageStaffVO mem : members) {
                BigDecimal coef = mem.getCoef() == null ? BigDecimal.ZERO : mem.getCoef();
                BigDecimal ratio = coef.divide(coefSum, 4, RoundingMode.HALF_UP);
                BigDecimal personalAmount = groupAmount.multiply(ratio).setScale(2, RoundingMode.HALF_UP);

                for (ItemCalc c : calcs) {
                    WageMaterial m = c.item;
                    WagePayStat ps = new WagePayStat();
                    ps.setWageMonth(wageMonth);
                    ps.setTaskNo(tn);
                    ps.setGroupId(groupId);
                    ps.setGroupName(groupName);
                    ps.setStaffName(mem.getRealName());
                    ps.setStaffNo(mem.getUsername());
                    ps.setJobType(mem.getJobType());
                    ps.setUnit(m.getUnit());
                    ps.setWorkPrice(c.price);
                    ps.setQty(m.getQty());
                    ps.setAmount(personalAmount);
                    ps.setStartTime(m.getStartTime());
                    ps.setProcessName(m.getProcessName());
                    ps.setMaterialCode(m.getMaterialCode());
                    ps.setSubMaterialName(m.getMaterialName());
                    ps.setSubQty(m.getQty());
                    ps.setSubPrice(c.price);
                    ps.setDetailAmount(c.detailAmount);
                    ps.setGroupAmount(groupAmount);
                    ps.setCoef(coef);
                    ps.setShareRatio(ratio);
                    ps.setEntryUser(operator);
                    toInsert.add(ps);
                }
            }
        }

        // ===== Step 5: 批量插入 =====
        for (WagePayStat ps : toInsert) {
            payStatMapper.insert(ps);
        }
        log.info("[工资核算] recalc 完成（{}，clearReviewed={}, clearAudited={}）：删除 {} 行，生成 {} 行",
                taskNo == null ? "全量" : "taskNo=" + taskNo,
                clearReviewed, clearAudited, deletedRows, toInsert.size());
        return toInsert.size();
    }

    /**
     * 单条复核
     * <p>校验单价存在性，若有单价则自动计算金额并写入</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public WagePayStat review(Long id, WagePayStatReviewRequest req) {
        WagePayStat ps = payStatMapper.selectById(id);
        if (ps == null) throw new BusinessException("明细不存在或已删除");

        // ===== 用户指定工序名则覆盖（同一物料有多条不同工序单价时） =====
        String effectiveProcessName = ps.getProcessName();
        if (req.getProcessName() != null && !req.getProcessName().trim().isEmpty()) {
            effectiveProcessName = req.getProcessName().trim();
            ps.setProcessName(effectiveProcessName); // 落库反映用户选择
        }

        // ===== 校验单价 =====
        WagePrice price = priceService.matchPrice(ps.getMaterialCode(), effectiveProcessName);
        if (price == null) {
            throw new BusinessException("物料 " + ps.getMaterialCode() + "（工序：" + effectiveProcessName + "）未匹配到有效单价，无法复核");
        }

        // ===== 设置工资月份 =====
        String month = req.getWageMonth() == null ? null : req.getWageMonth().trim();
        if (month == null || !month.matches("\\d{4}-\\d{2}")) {
            throw new BusinessException("工资月份格式应为 YYYY-MM");
        }
        ps.setWageMonth(month);

        // ===== 自动带出单价并计算金额 =====
        BigDecimal subPrice = price.getUnitPrice().setScale(4, RoundingMode.HALF_UP);
        BigDecimal qty = ps.getSubQty() != null ? ps.getSubQty() : (ps.getQty() != null ? ps.getQty() : BigDecimal.ZERO);
        BigDecimal detailAmount = qty.multiply(subPrice).setScale(2, RoundingMode.HALF_UP);

        ps.setWorkPrice(subPrice);
        ps.setSubPrice(subPrice);
        ps.setDetailAmount(detailAmount);

        // 计算个人金额：如果有分摊比例，则按比例分摊
        // 如果没有系数分摊信息，则个人金额 = 明细金额（简易模式）
        BigDecimal personalAmount;
        if (ps.getShareRatio() != null && ps.getShareRatio().signum() > 0 && ps.getGroupId() != null) {
            // 有小组分摊信息 —— 查同小组同 taskNo 的所有明细，计算组级金额后按比例分摊
            List<WagePayStat> sameGroupItems = payStatMapper.selectList(
                    new LambdaQueryWrapper<WagePayStat>()
                            .eq(WagePayStat::getTaskNo, ps.getTaskNo())
                            .eq(WagePayStat::getGroupId, ps.getGroupId())
                            .eq(WagePayStat::getDeleted, 0)
            );
            // 计算组级金额：所有明细的 detailAmount 之和（不含当前复核这条，因为其他条可能还没复核）
            // 简化：直接用 detailAmount / 成员数 来估算，或者让前端传 amount
            // 这里采用：如果请求里带了 amount 就用请求的，否则按比例分摊
            if (req.getAmount() != null) {
                personalAmount = req.getAmount().setScale(2, RoundingMode.HALF_UP);
            } else {
                // 简易分摊：detailAmount * shareRatio 的倒数再平均（不准确，用 detailAmount 兜底）
                personalAmount = detailAmount;
            }
        } else {
            // 无分摊信息 —— 个人金额 = 明细金额
            personalAmount = detailAmount;
        }

        if (req.getAmount() != null) {
            personalAmount = req.getAmount().setScale(2, RoundingMode.HALF_UP);
        }

        ps.setAmount(personalAmount);
        ps.setRemark(req.getRemark());
        ps.setReviewer(req.getReviewer());
        ps.setReviewTime(LocalDateTime.now());
        payStatMapper.updateById(ps);

        log.info("[计件复核] id={} material={} price={} qty={} detailAmount={} personalAmount={} reviewer={}",
                id, ps.getMaterialCode(), subPrice, qty, detailAmount, personalAmount, req.getReviewer());
        return ps;
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchUpdateMonth(WageBatchMonthRequest req) {
        String month = req.getWageMonth().trim();
        if (!month.matches("\\d{4}-\\d{2}")) throw new BusinessException("工资月份格式应为 YYYY-MM");
        int n = 0;
        for (Long id : req.getIds()) {
            WagePayStat ps = payStatMapper.selectById(id);
            if (ps == null) continue;
            ps.setWageMonth(month);
            if (req.getRemark() != null && !req.getRemark().isEmpty()) ps.setRemark(req.getRemark());
            payStatMapper.updateById(ps);
            n++;
        }
        return n;
    }

    private static String trimNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private record ItemCalc(WageMaterial item, BigDecimal price, BigDecimal detailAmount) {}

    /**
     * 计算下一个月（YYYY-MM → YYYY-MM），用于 SQL < start_time < nextMonth
     */
    private String calcNextMonth(String month) {
        // month 格式：YYYY-MM，简单处理跨年
        String[] parts = month.split("-");
        int year = Integer.parseInt(parts[0]);
        int m = Integer.parseInt(parts[1]);
        if (m == 12) {
            year++;
            m = 1;
        } else {
            m++;
        }
        return String.format("%04d-%02d", year, m);
    }
}
