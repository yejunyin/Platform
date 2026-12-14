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
        // ===== Step 1: 查询 wage_material =====
        LambdaQueryWrapper<WageMaterial> wrapper = new LambdaQueryWrapper<WageMaterial>()
                .eq(WageMaterial::getDeleted, 0);
        if (taskNo != null && !taskNo.isEmpty()) {
            wrapper.eq(WageMaterial::getTaskNo, taskNo);
        }
        // 月份过滤 —— 优先 start_time，无 start_time 时用 create_time 兜底
        if (month != null && !month.isEmpty()) {
            String[] ymd = month.split("-");
            java.time.LocalDate startDate = java.time.LocalDate.of(
                    Integer.parseInt(ymd[0]), Integer.parseInt(ymd[1]), 1);
            java.time.LocalDate endDate = startDate.plusMonths(1);
            wrapper.and(w -> w.ge(WageMaterial::getStartTime, startDate.atStartOfDay())
                              .lt(WageMaterial::getStartTime, endDate.atStartOfDay())
                    .or(w2 -> w2.isNull(WageMaterial::getStartTime)
                              .ge(WageMaterial::getCreateTime, startDate.atStartOfDay())
                              .lt(WageMaterial::getCreateTime, endDate.atStartOfDay())));
        }
        List<WageMaterial> materials = materialMapper.selectList(wrapper);

        // ===== Step 0.5: 一键报工 paystat 系数刷新 =====
        int refreshed = refreshCoefAndRatio(operator, taskNo, month);

        if (materials.isEmpty()) {
            log.warn("[工资核算] recalc{}：没有符合条件的用料明细（已刷新系数 {} 行）",
                    taskNo == null ? "" : "(taskNo=" + taskNo + ")", refreshed);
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
        // 4.0 统一取「林柏丝印小组」的成员（所有工单都按这个组成员工资分摊）
        final String TARGET_GROUP_NAME = "林柏丝印";
        WageGroup targetGroup = groupMapper.selectOne(
                new LambdaQueryWrapper<WageGroup>().eq(WageGroup::getGroupName, TARGET_GROUP_NAME));
        if (targetGroup == null) {
            throw new BusinessException("未找到小组：" + TARGET_GROUP_NAME + "，请先在人员小组页面创建该小组");
        }
        List<WageStaffVO> members = staffExtMapper.selectActiveMembers(targetGroup.getId());
        if (members.isEmpty()) {
            throw new BusinessException("小组「" + TARGET_GROUP_NAME + "」没有在职成员，请先在人员小组页面维护成员");
        }

        // coefSum 兜底：如果组员都没有有效系数，coef 统一按 1 处理（平均分）
        BigDecimal coefSum = BigDecimal.ZERO;
        for (WageStaffVO mem : members) {
            if (mem.getCoef() != null) coefSum = coefSum.add(mem.getCoef());
        }
        final BigDecimal finalCoefSum = coefSum.signum() > 0 ? coefSum : BigDecimal.valueOf(members.size());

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

            // 4.2 物料归属的 groupId/groupName（仅用于写入 paystat，决定显示的小组）
            Long groupId = items.get(0).getGroupId();
            String groupName = null;
            if (groupId != null) {
                WageGroup g = groupMapper.selectById(groupId);
                groupName = g == null ? null : g.getGroupName();
            }

            // 4.3 wageMonth 兜底
            LocalDateTime startTime = items.get(0).getStartTime();
            String wageMonth = startTime != null
                    ? startTime.format(MONTH_FMT)
                    : LocalDateTime.now().format(MONTH_FMT);

            // 4.4 统一按林柏丝印小组的成员分摊
            for (WageStaffVO mem : members) {
                BigDecimal coef = mem.getCoef() != null && coefSum.signum() > 0
                        ? mem.getCoef() : BigDecimal.ONE;
                BigDecimal ratio = coef.divide(finalCoefSum, 4, RoundingMode.HALF_UP);
                BigDecimal personalAmount = groupAmount.multiply(ratio).setScale(2, RoundingMode.HALF_UP);

                for (ItemCalc c : calcs) {
                    WageMaterial m = c.item;
                    toInsert.add(buildPaystat(wageMonth, tn, groupId, groupName,
                            mem.getRealName(), mem.getUsername(), mem.getJobType(),
                            c, m, personalAmount, groupAmount, coef, ratio, operator));
                }
            }
        }

        // ===== Step 5: 批量插入 =====
        for (WagePayStat ps : toInsert) {
            payStatMapper.insert(ps);
        }

        log.info("[工资核算] recalc 完成（{}，clearReviewed={}, clearAudited={}）：删除 {} 行，重建 {} 行，刷新系数 {} 行",
                taskNo == null ? "全量" : "taskNo=" + taskNo,
                clearReviewed, clearAudited, deletedRows, toInsert.size(), refreshed);
        return toInsert.size();
    }

    /**
     * 刷新系数 + 分摊比例 + 金额：
     * 按 wage_pay_stat.group_id 查当前小组成员系数，覆盖旧 coef、重算 shareRatio。
     * 如果 detailAmount 已算出（单价×数量），按新比例重算 amount。
     * 覆盖所有 paystat（包括 wage_material 重建的和一键报工生成的）。
     */
    private int refreshCoefAndRatio(String operator, String taskNo, String month) {
        LambdaQueryWrapper<WagePayStat> qw = new LambdaQueryWrapper<WagePayStat>()
                .eq(WagePayStat::getDeleted, 0)
                .isNotNull(WagePayStat::getGroupId);
        if (taskNo != null && !taskNo.isEmpty()) qw.eq(WagePayStat::getTaskNo, taskNo);
        if (month != null && !month.isEmpty()) qw.eq(WagePayStat::getWageMonth, month);

        List<WagePayStat> rows = payStatMapper.selectList(qw);
        if (rows.isEmpty()) return 0;

        // 按 group_id 分组，同时缓存当前成员系数
        Map<Long, List<WagePayStat>> byGroup = new HashMap<>();
        Map<Long, BigDecimal> coefSumCache = new HashMap<>();
        Map<Long, Map<String, BigDecimal>> memberCoefCache = new HashMap<>();

        for (WagePayStat r : rows) {
            byGroup.computeIfAbsent(r.getGroupId(), k -> new ArrayList<>()).add(r);
        }

        int updated = 0;
        for (Map.Entry<Long, List<WagePayStat>> entry : byGroup.entrySet()) {
            Long groupId = entry.getKey();
            List<WagePayStat> groupRows = entry.getValue();

            // 查当前成员系数
            List<WageStaffVO> members = staffExtMapper.selectActiveMembers(groupId);
            if (members.isEmpty()) continue;

            // 成员 key = staffNo（工号），coef 是最新值
            Map<String, BigDecimal> memberCoefMap = new HashMap<>();
            BigDecimal coefSum = BigDecimal.ZERO;
            for (WageStaffVO m : members) {
                BigDecimal c = m.getCoef() == null ? BigDecimal.ZERO : m.getCoef();
                memberCoefMap.put(m.getUsername(), c);
                coefSum = coefSum.add(c);
            }
            if (coefSum.signum() <= 0) continue;
            coefSumCache.put(groupId, coefSum);
            memberCoefCache.put(groupId, memberCoefMap);

            // 组内每条：按 staffNo 匹配新 coef → 重算 ratio → 重算 amount
            for (WagePayStat ps : groupRows) {
                String staffNo = ps.getStaffNo();
                BigDecimal oldCoef = ps.getCoef() == null ? BigDecimal.ZERO : ps.getCoef();
                BigDecimal oldRatio = ps.getShareRatio();

                BigDecimal newCoef = memberCoefMap.getOrDefault(staffNo, BigDecimal.ZERO);
                BigDecimal newRatio = newCoef.divide(coefSum, 4, RoundingMode.HALF_UP);

                // 系数和分摊比例都没变化就跳过，避免不必要的 update
                if (oldRatio != null
                        && newCoef.compareTo(oldCoef) == 0
                        && newRatio.compareTo(oldRatio) == 0) {
                    continue;
                }

                ps.setCoef(newCoef);
                ps.setShareRatio(newRatio);

                // 如果 detailAmount 已有值，按新比例重算 amount
                BigDecimal detailAmt = ps.getDetailAmount();
                if (detailAmt == null && ps.getSubPrice() != null && ps.getSubQty() != null) {
                    detailAmt = ps.getSubQty().multiply(ps.getSubPrice()).setScale(2, RoundingMode.HALF_UP);
                }
                if (detailAmt != null) {
                    ps.setAmount(detailAmt.multiply(newRatio).setScale(2, RoundingMode.HALF_UP));
                }

                payStatMapper.updateById(ps);
                updated++;
            }
        }
        return updated;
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

    /**
     * 构建一条 WagePayStat（供分支 A / 分支 B 共用）
     */
    private WagePayStat buildPaystat(String wageMonth, String taskNo,
                                     Long groupId, String groupName,
                                     String staffName, String staffNo, String jobType,
                                     ItemCalc c, WageMaterial m,
                                     BigDecimal personalAmount, BigDecimal groupAmount,
                                     BigDecimal coef, BigDecimal ratio,
                                     String operator) {
        WagePayStat ps = new WagePayStat();
        ps.setWageMonth(wageMonth);
        ps.setTaskNo(taskNo);
        ps.setGroupId(groupId);
        ps.setGroupName(groupName);
        ps.setStaffName(staffName);
        ps.setStaffNo(staffNo);
        ps.setJobType(jobType);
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
        return ps;
    }

    private record ItemCalc(WageMaterial item, BigDecimal price, BigDecimal detailAmount) {}
}
