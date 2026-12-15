package com.enterprise.brain.task.wage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.dto.PageVO;
import com.enterprise.brain.task.wage.dto.WageCheckReportRequest;
import com.enterprise.brain.task.wage.dto.WageCheckReportVO;
import com.enterprise.brain.task.wage.entity.WageCheckReport;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.mapper.WageCheckReportMapper;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * 工资核算 - 检验报告服务
 */
@Slf4j
@Service
public class WageCheckReportService {

    @Resource
    private WageCheckReportMapper checkReportMapper;

    @Resource
    private WagePayStatMapper payStatMapper;

    /**
     * 录入检验报告 + 累加 wage_pay_stat.defect_qty
     */
    @Transactional(rollbackFor = Exception.class)
    public WageCheckReportVO create(WageCheckReportRequest req) {
        // 1. 校验
        if (req.getDefectQty().compareTo(req.getCheckQty()) > 0) {
            throw new BusinessException("不良数量不能大于检验数量");
        }

        // 2. 计算合格数 + 保存主表
        WageCheckReport report = new WageCheckReport();
        BeanUtils.copyProperties(req, report);
        BigDecimal qualified = req.getCheckQty().subtract(req.getDefectQty());
        report.setQualifiedQty(qualified);
        report.setCheckTime(LocalDateTime.now());
        report.setCreateTime(LocalDateTime.now());
        report.setUpdateTime(LocalDateTime.now());
        checkReportMapper.insert(report);
        log.info("[检验报告] 已保存 id={} taskNo={} checkQty={} defectQty={}",
                report.getId(), report.getTaskNo(), report.getCheckQty(), report.getDefectQty());

        // 3. 累加 wage_pay_stat.defect_qty（按 task_no + material_code 匹配）
        if (req.getDefectQty().signum() > 0) {
            int updated;
            if (req.getMaterialCode() != null && !req.getMaterialCode().isBlank()) {
                updated = payStatMapper.accumulateDefectQty(
                        report.getTaskNo(), req.getMaterialCode(), req.getDefectQty());
            } else {
                updated = payStatMapper.accumulateDefectQtyByTaskNo(
                        report.getTaskNo(), req.getDefectQty());
            }
            log.info("[检验报告] 已累加 wage_pay_stat.defect_qty 影响 {} 行", updated);
        }

        return toVO(report);
    }

    /**
     * 分页查询
     */
    public PageVO<WageCheckReportVO> page(String taskNo, String checker,
                                           int pageNum, int pageSize) {
        LambdaQueryWrapper<WageCheckReport> w = new LambdaQueryWrapper<>();
        if (taskNo != null && !taskNo.isBlank()) {
            w.like(WageCheckReport::getTaskNo, taskNo);
        }
        if (checker != null && !checker.isBlank()) {
            w.like(WageCheckReport::getChecker, checker);
        }
        w.orderByDesc(WageCheckReport::getCheckTime);

        Page<WageCheckReport> page = checkReportMapper.selectPage(
                Page.of(pageNum, pageSize), w);

        PageVO<WageCheckReportVO> vo = new PageVO<>();
        vo.setTotal(page.getTotal());
        vo.setPageNum(pageNum);
        vo.setPageSize(pageSize);
        vo.setTotalPages((int) Math.ceil((double) page.getTotal() / pageSize));
        vo.setList(page.getRecords().stream().map(this::toVO).toList());
        return vo;
    }

    private WageCheckReportVO toVO(WageCheckReport r) {
        WageCheckReportVO vo = new WageCheckReportVO();
        BeanUtils.copyProperties(r, vo);
        if (r.getCheckQty() != null && r.getCheckQty().signum() > 0) {
            BigDecimal rate = r.getQualifiedQty()
                    .divide(r.getCheckQty(), 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2, RoundingMode.HALF_UP);
            vo.setYieldRate(rate);
        } else {
            vo.setYieldRate(BigDecimal.ZERO);
        }
        return vo;
    }
}
