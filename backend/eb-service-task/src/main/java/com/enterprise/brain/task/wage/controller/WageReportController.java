package com.enterprise.brain.task.wage.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.wage.dto.PageVO;
import com.enterprise.brain.task.wage.dto.WageReportRowVO;
import com.enterprise.brain.task.wage.entity.WageReportDone;
import com.enterprise.brain.task.wage.mapper.WageReportDoneMapper;
import com.enterprise.brain.task.wage.service.KingdeeWageService;
import com.enterprise.brain.task.wage.service.WageReportService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 工资核算-生产汇报单查询 & 一键报工
 */
@RestController
@RequestMapping("/api/v1/wage/report")
@Tag(name = "工资核算-生产汇报单查询")
public class WageReportController {

    @Resource
    private KingdeeWageService kingdeeWageService;
    @Resource
    private WageReportService reportService;
    @Resource
    private WageReportDoneMapper reportDoneMapper;

    /**
     * 按汇报单编号查询金蝶《生产汇报单》明细
     */
    @GetMapping("/query")
    public Result<List<WageReportRowVO>> queryByBillNo(@RequestParam String billNo) {
        List<WageReportRowVO> rows = kingdeeWageService.queryReportByBillNo(billNo);
        return Result.success(rows);
    }

    /**
     * 一键报工：按汇报单置完工本地 wage_material 并生成计件复核记录
     * <p>请求体：{"billNo": "RBNO...", "operator": "张三"}</p>
     */
    @PostMapping("/do")
    public Result<Map<String, Object>> report(@RequestBody Map<String, String> body) {
        String billNo = body.get("billNo");
        String operator = body.get("operator");
        int payStatCount = reportService.reportDone(billNo, operator);
        return Result.success("一键报工成功", Map.of("payStatCount", payStatCount));
    }

    /**
     * 历史报工记录分页查询
     */
    @GetMapping("/history")
    public Result<PageVO<WageReportDone>> history(@RequestParam(required = false) String keyword,
                                                  @RequestParam(defaultValue = "1") int pageNum,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        LambdaQueryWrapper<WageReportDone> wrapper = new LambdaQueryWrapper<WageReportDone>()
                .orderByDesc(WageReportDone::getCreateTime);
        if (keyword != null && !keyword.trim().isEmpty()) {
            wrapper.like(WageReportDone::getBillNo, keyword.trim());
        }
        List<WageReportDone> all = reportDoneMapper.selectList(wrapper);
        return Result.success(PageVO.of(all, pageNum, pageSize));
    }
}
