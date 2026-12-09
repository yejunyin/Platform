package com.enterprise.brain.task.wage.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.wage.dto.WagePayStatReviewRequest;
import com.enterprise.brain.task.wage.dto.WageBatchMonthRequest;
import com.enterprise.brain.task.wage.dto.WageRecalcRequest;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.enterprise.brain.task.wage.scheduler.WageInstockSyncScheduler;
import com.enterprise.brain.task.wage.service.WagePayStatService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 工资核算-计件复核（工资统计明细）
 */
@RestController
@RequestMapping("/api/v1/wage/paystat")
@Tag(name = "工资核算-计件复核")
public class WagePayStatController {

    @Resource
    private WagePayStatService payStatService;

    @Resource
    private WagePayStatMapper payStatMapper;

    @Resource
    private WageInstockSyncScheduler instockSyncScheduler;

    @GetMapping
    public Result<List<WagePayStat>> list(@RequestParam(required = false) String month,
                                          @RequestParam(required = false) Long groupId,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) String reviewStatus) {
        return Result.success(payStatService.list(month, groupId, keyword, reviewStatus));
    }

    @GetMapping("/months")
    public Result<List<String>> months() {
        return Result.success(payStatService.months());
    }

    /** 重新计算（策略化清除，支持清除已复核/已审核记录） */
    @PostMapping("/recalc")
    public Result<Map<String, Integer>> recalc(@RequestBody(required = false) WageRecalcRequest req) {
        if (req == null) req = new WageRecalcRequest();
        int count = payStatService.recalc(req);
        return Result.success("重新计算完成", Map.of("count", count));
    }

    /** 单条复核 */
    @PutMapping("/{id}")
    public Result<WagePayStat> review(@PathVariable Long id,
                                      @Valid @RequestBody WagePayStatReviewRequest request) {
        return Result.success("复核完成", payStatService.review(id, request));
    }

    /** 批量录入工资月份 */
    @PutMapping("/batch-month")
    public Result<Map<String, Integer>> batchMonth(@Valid @RequestBody WageBatchMonthRequest request) {
        int n = payStatService.batchUpdateMonth(request);
        return Result.success("已更新 " + n + " 条", Map.of("count", n));
    }

    /** 手动触发入库数量同步（全量覆盖，以金蝶最新结果为准） */
    @PostMapping("/sync-instock")
    public Result<Map<String, Object>> syncInstock() {
        Map<String, Object> result = instockSyncScheduler.doSync();
        return Result.success(result);
    }

    /** 预览一键复核匹配数量（未复核 + 单价>0 + 入库数量=报工数量） */
    @GetMapping("/auto-review-preview")
    public Result<Map<String, Integer>> autoReviewPreview() {
        int count = payStatMapper.countForAutoReview();
        return Result.success(Map.of("matchCount", count));
    }

    /**
     * 一键复核：自动复核所有满足条件的行
     * <p>条件：未复核 + 单价>0 + 入库数量已同步 + 入库数量 = 报工数量</p>
     * @param reviewer 复核人（前端传当前登录用户的工号或姓名）
     */
    @PostMapping("/auto-review")
    public Result<Map<String, Integer>> autoReview(@RequestParam(defaultValue = "system") String reviewer) {
        int count = payStatMapper.autoReview(reviewer);
        return Result.success("一键复核完成", Map.of("reviewedCount", count));
    }
}
