package com.enterprise.brain.task.wage.service;

import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.dto.WageAuditRequest;
import com.enterprise.brain.task.wage.dto.WageSummaryVO;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.entity.WageRecord;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.enterprise.brain.task.wage.mapper.WageRecordMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工资管理：paystat 按 工资月份 + 工号 + 工资单号 实时汇总；
 * 同一人同一月可以有多条工资批次（先有已审核的，后又复核了新明细 → 新批次待审核）
 */
@Service
public class WageRecordService {

    @Resource
    private WagePayStatMapper payStatMapper;
    @Resource
    private WageRecordMapper recordMapper;

    /** 工资单号基础规则 WG{YYYYMM}-{工号}（不带序号，序号在生成时追加） */
    public static String baseWageNoOf(String month, String staffNo) {
        return "WG" + month.replace("-", "") + "-" + staffNo;
    }

    /** 生成带批次序号的工资单号：首次不带序号，后续追加 -2, -3 ... */
    public static String generateWageNo(WageRecordMapper recordMapper, String month, String staffNo) {
        String base = baseWageNoOf(month, staffNo);
        List<WageRecord> existing = recordMapper.selectListByMonthAndStaff(month, staffNo);
        int maxSeq = 0;
        for (WageRecord r : existing) {
            String no = r.getWageNo();
            if (no == null || !no.startsWith(base)) continue;
            String suffix = no.substring(base.length());
            if (suffix.isEmpty()) {
                maxSeq = Math.max(maxSeq, 1);
            } else if (suffix.startsWith("-")) {
                try {
                    int seq = Integer.parseInt(suffix.substring(1));
                    maxSeq = Math.max(maxSeq, seq);
                } catch (NumberFormatException ignored) {}
            }
        }
        return maxSeq == 0 ? base : base + "-" + (maxSeq + 1);
    }

    public List<WageSummaryVO> summary(String month, String keyword, String auditStatus) {
        String kw = keyword == null ? null : keyword.trim();
        if (kw != null && kw.isEmpty()) {
            kw = null;
        }
        String m = month == null || month.trim().isEmpty() ? null : month.trim();
        String aud = auditStatus == null || auditStatus.trim().isEmpty() ? null : auditStatus.trim();

        // 取全部明细（已复核 + 未复核）
        List<WagePayStat> rows = payStatMapper.selectStatList(m, null, null, null);

        // 按 月份 + 工号 + wage_no 归并（wage_no 为空的，所有未绑定复核明细归到同一组）
        Map<String, WageSummaryVO> map = new LinkedHashMap<>();
        for (WagePayStat r : rows) {
            boolean reviewed = r.getReviewer() != null;
            // 已复核 + 有 wage_no → 按 wage_no 分组（已审核批次）
            // 已复核 + 无 wage_no → 归为"新待审核批次"（统一 key=空串）
            // 未复核 → 归为"待复核"组（key=U）
            String wageNo = r.getWageNo();
            String key;
            if (reviewed) {
                key = r.getWageMonth() + "|" + r.getStaffNo() + "|" + (wageNo != null ? wageNo : "NEW");
            } else {
                key = r.getWageMonth() + "|" + r.getStaffNo() + "|U";
            }

            WageSummaryVO vo = map.computeIfAbsent(key, k -> {
                WageSummaryVO v = new WageSummaryVO();
                v.setWageMonth(r.getWageMonth());
                v.setStaffNo(r.getStaffNo());
                v.setStaffName(r.getStaffName());
                v.setGroupId(r.getGroupId());
                v.setGroupName(r.getGroupName());
                v.setJobType(r.getJobType());
                v.setReviewed(reviewed);
                v.setDetailCount(0);
                v.setPieceAmount(BigDecimal.ZERO);
                if (reviewed) {
                    v.setWageNo(wageNo); // 已审核批次有 wageNo，新批次为 null
                } else {
                    v.setWageNo(null);
                }
                return v;
            });
            vo.setDetailCount(vo.getDetailCount() + 1);
            if (r.getAmount() != null) {
                vo.setPieceAmount(vo.getPieceAmount().add(r.getAmount()));
            }
            if ((vo.getStaffName() == null || vo.getStaffName().isEmpty()) && r.getStaffName() != null) {
                vo.setStaffName(r.getStaffName());
            }
            if (vo.getGroupId() == null && r.getGroupId() != null) {
                vo.setGroupId(r.getGroupId());
                vo.setGroupName(r.getGroupName());
                vo.setJobType(r.getJobType());
            }
        }

        // 填充审核状态
        List<WageSummaryVO> list = new ArrayList<>(map.values());
        for (WageSummaryVO vo : list) {
            if (!Boolean.TRUE.equals(vo.getReviewed())) {
                // 未复核明细聚合行：不进入工资审核流程
                vo.setAuditStatus("待复核");
                vo.setWageNo(null);
                continue;
            }
            // 已复核：看 wageNo
            if (vo.getWageNo() == null) {
                // 新复核的，还没审核过 → 未生成 wage_record，需要审核
                vo.setAuditStatus("未生成");
            } else {
                // 已绑定 wageNo → 查对应的 wage_record
                WageRecord rec = recordMapper.selectByWageNo(vo.getWageNo());
                if (rec == null) {
                    vo.setAuditStatus("未生成");
                } else {
                    vo.setAuditStatus(rec.getAuditStatus());
                }
            }
        }

        // 关键词 + 状态筛选
        List<WageSummaryVO> filtered = new ArrayList<>();
        for (WageSummaryVO vo : list) {
            if (kw != null && !(contains(vo.getStaffName(), kw) || contains(vo.getStaffNo(), kw)
                    || contains(vo.getGroupName(), kw) || contains(vo.getJobType(), kw))) {
                continue;
            }
            if (aud != null && !aud.equals(vo.getAuditStatus())) {
                continue;
            }
            filtered.add(vo);
        }

        // 排序：月份倒序 → 工号 → 已复核行在前
        filtered.sort(Comparator
                .comparing(WageSummaryVO::getWageMonth).reversed()
                .thenComparing(WageSummaryVO::getStaffNo)
                .thenComparing(Comparator.comparing(WageSummaryVO::getReviewed).reversed()));
        return filtered;
    }

    /**
     * 单条审核/驳回：按 month + staffNo + wageNo 定位具体批次
     * <p>同一人同一月可以有多条工资记录，每条用 wageNo 区分。</p>
     *
     * @param wageNo 工资单号：null 表示新复核的未绑定批次，需要先生成 wage_record 并绑定 paystat
     */
    @Transactional(rollbackFor = Exception.class)
    public WageRecord auditOne(WageAuditRequest req) {
        if (req.getMonth() == null || req.getStaffNo() == null) {
            throw new BusinessException("缺少月份或工号");
        }

        boolean approved = !Boolean.FALSE.equals(req.getApproved());
        String month = req.getMonth();
        String staffNo = req.getStaffNo();

        if (approved) {
            // 审核通过
            WageRecord rec = ensureRecord(month, staffNo, req.getWageNo());
            rec.setAuditStatus("已审核");
            rec.setAuditor(req.getAuditor());
            rec.setSettleDate(LocalDate.now());
            recordMapper.updateById(rec);
            return rec;
        }

        // ===== 驳回 =====
        if (req.getWageNo() != null && !req.getWageNo().isEmpty()) {
            // 驳回的是已审核批次：清空这批 paystat 的 wage_no + 删除 wage_record
            payStatMapper.clearWageNoByWageNo(req.getWageNo());
            List<WageRecord> recs = recordMapper.selectListByWageNo(req.getWageNo());
            for (WageRecord rec : recs) {
                recordMapper.deleteById(rec.getId());
            }
        } else {
            // 驳回的是新复核未绑定批次：回滚 reviewer + 删除 wage_record
            payStatMapper.resetReviewerByMonthAndStaff(month, staffNo);
            String base = baseWageNoOf(month, staffNo);
            // 清理该人该月所有 wage_record（因为新批次还没绑定 wageNo，驳回应该全部清空）
            List<WageRecord> recs = recordMapper.selectListByMonthAndStaff(month, staffNo);
            for (WageRecord rec : recs) {
                recordMapper.deleteById(rec.getId());
            }
        }
        return null;
    }

    /**
     * 批量审核通过（当前筛选范围内已复核汇总行，跳过"待复核"和"已审核"行）
     */
    @Transactional(rollbackFor = Exception.class)
    public int auditBatch(WageAuditRequest req) {
        List<WageSummaryVO> rows = summary(req.getMonth(), req.getKeyword(), req.getAuditStatus());
        int n = 0;
        for (WageSummaryVO vo : rows) {
            if (!Boolean.TRUE.equals(vo.getReviewed())) continue;
            if ("已审核".equals(vo.getAuditStatus())) continue;
            WageRecord rec = ensureRecord(vo.getWageMonth(), vo.getStaffNo(), vo.getWageNo());
            rec.setAuditStatus("已审核");
            rec.setAuditor(req.getAuditor());
            rec.setSettleDate(LocalDate.now());
            recordMapper.updateById(rec);
            n++;
        }
        return n;
    }

    /**
     * 确保工资表记录存在：
     * <p>
     * - wageNo 不为空 → 已有 wage_record，直接更新
     * - wageNo 为空 → 新批次，生成新 wageNo + 新 wage_record + 绑定 paystat
     * </p>
     */
    private WageRecord ensureRecord(String month, String staffNo, String wageNo) {
        if (wageNo != null && !wageNo.isEmpty()) {
            // 已有 wageNo → 查现有 wage_record
            WageRecord rec = recordMapper.selectByWageNo(wageNo);
            if (rec != null) {
                // 更新金额（取实时汇总值）
                List<WagePayStat> payList = payStatMapper.selectStatList(month, null, null, null);
                BigDecimal total = BigDecimal.ZERO;
                String staffName = null, groupName = null;
                Long groupId = null;
                String jobType = null;
                for (WagePayStat ps : payList) {
                    if (wageNo.equals(ps.getWageNo()) && ps.getReviewer() != null) {
                        if (ps.getAmount() != null) total = total.add(ps.getAmount());
                        if (staffName == null) staffName = ps.getStaffName();
                        if (groupId == null && ps.getGroupId() != null) {
                            groupId = ps.getGroupId();
                            groupName = ps.getGroupName();
                            jobType = ps.getJobType();
                        }
                    }
                }
                rec.setPieceAmount(total);
                if (staffName != null) rec.setStaffName(staffName);
                rec.setGroupId(groupId);
                rec.setGroupName(groupName);
                return rec;
            }
        }

        // 新批次：生成新 wageNo + 新 wage_record + 绑定 paystat
        String newWageNo = generateWageNo(recordMapper, month, staffNo);

        // 计算这批明细的汇总金额（已复核 + wage_no 为空）
        List<WagePayStat> payList = payStatMapper.selectStatList(month, null, null, null);
        BigDecimal total = BigDecimal.ZERO;
        String staffName = null, groupName = null;
        Long groupId = null;
        String jobType = null;
        int detailCount = 0;
        for (WagePayStat ps : payList) {
            if (month.equals(ps.getWageMonth())
                    && staffNo.equals(ps.getStaffNo())
                    && ps.getReviewer() != null
                    && ps.getWageNo() == null) {
                if (ps.getAmount() != null) total = total.add(ps.getAmount());
                if (staffName == null) staffName = ps.getStaffName();
                if (groupId == null && ps.getGroupId() != null) {
                    groupId = ps.getGroupId();
                    groupName = ps.getGroupName();
                    jobType = ps.getJobType();
                }
                detailCount++;
            }
        }
        if (detailCount == 0) {
            throw new BusinessException("该月份/工号无已复核且未绑定的计件明细，无法审核");
        }

        // 绑定 paystat 到新 wageNo
        payStatMapper.bindWageNoForUnboundReviewed(newWageNo, month, staffNo);

        // 创建新 wage_record
        WageRecord rec = new WageRecord();
        rec.setWageNo(newWageNo);
        rec.setStaffName(staffName);
        rec.setStaffNo(staffNo);
        rec.setGroupId(groupId);
        rec.setGroupName(groupName);
        rec.setSettlePeriod(month);
        rec.setPieceAmount(total);
        rec.setAuditStatus("待审核");
        recordMapper.insert(rec);
        return rec;
    }

    private static boolean contains(String s, String kw) {
        return s != null && s.contains(kw);
    }
}
