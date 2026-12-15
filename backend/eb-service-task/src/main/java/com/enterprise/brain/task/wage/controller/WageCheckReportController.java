package com.enterprise.brain.task.wage.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.wage.dto.PageVO;
import com.enterprise.brain.task.wage.dto.WageCheckReportRequest;
import com.enterprise.brain.task.wage.dto.WageCheckReportVO;
import com.enterprise.brain.task.wage.service.WageCheckReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/**
 * 工资核算 - 检验报告
 */
@RestController
@RequestMapping("/api/v1/wage/check-report")
@Tag(name = "工资核算-检验报告")
public class WageCheckReportController {

    @Resource
    private WageCheckReportService checkReportService;

    /** 录入检验报告 */
    @PostMapping
    @Operation(summary = "录入检验报告",
            description = "按生产任务单号录入检验数量与不良数量，同时累加 wage_pay_stat.defect_qty")
    public Result<WageCheckReportVO> create(@Valid @RequestBody WageCheckReportRequest req) {
        return Result.success("录入成功", checkReportService.create(req));
    }

    /** 分页查询 */
    @GetMapping("/page")
    public Result<PageVO<WageCheckReportVO>> page(
            @RequestParam(required = false) String taskNo,
            @RequestParam(required = false) String checker,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(checkReportService.page(taskNo, checker, pageNum, pageSize));
    }
}
