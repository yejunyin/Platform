package com.enterprise.brain.task.wage.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.wage.dto.PageVO;
import com.enterprise.brain.task.wage.dto.WageCheckReportRequest;
import com.enterprise.brain.task.wage.dto.WageCheckReportVO;
import com.enterprise.brain.task.wage.entity.WageMaterial;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.mapper.WageMaterialMapper;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.enterprise.brain.task.wage.service.WageCheckReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import lombok.Data;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工资核算 - 检验报告
 */
@RestController
@RequestMapping("/api/v1/wage/check-report")
@Tag(name = "工资核算-检验报告")
public class WageCheckReportController {

    @Resource
    private WageCheckReportService checkReportService;

    @Resource
    private WageMaterialMapper materialMapper;

    @Resource
    private WagePayStatMapper payStatMapper;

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

    /**
     * 按任务单号查询物料列表（用于自动带出 / 下拉选择）
     * <p>优先从 wage_material（用料清单）查，兜底 wage_pay_stat。</p>
     */
    @GetMapping("/materials")
    @Operation(summary = "按任务单号查物料", description = "返回该任务单下所有物料，含 code/name/unit/processName")
    public Result<List<MaterialOption>> listMaterialsByTaskNo(@RequestParam String taskNo) {
        if (taskNo == null || taskNo.isBlank()) {
            return Result.success(new ArrayList<>());
        }

        // Map 保持插入顺序，去重 key = materialCode
        Map<String, MaterialOption> map = new LinkedHashMap<>();

        // 1. 优先 wage_material
        List<WageMaterial> materials = materialMapper.selectMaterialsWithGroup(taskNo, null, null);
        if (materials != null && !materials.isEmpty()) {
            for (WageMaterial m : materials) {
                String code = m.getMaterialCode();
                if (code == null || code.isBlank()) continue;
                if (!map.containsKey(code)) {
                    MaterialOption opt = new MaterialOption();
                    opt.setMaterialCode(code);
                    opt.setMaterialName(m.getMaterialName());
                    opt.setUnit(m.getUnit());
                    opt.setProcessName(m.getProcessName());
                    map.put(code, opt);
                }
            }
        }

        // 2. 兜底 wage_pay_stat（如果 wage_material 没数据）
        if (map.isEmpty()) {
            LambdaQueryWrapper<WagePayStat> w = new LambdaQueryWrapper<WagePayStat>()
                    .eq(WagePayStat::getTaskNo, taskNo)
                    .select(WagePayStat::getMaterialCode, WagePayStat::getSubMaterialName,
                            WagePayStat::getUnit, WagePayStat::getProcessName);
            List<WagePayStat> stats = payStatMapper.selectList(w);
            if (stats != null) {
                for (WagePayStat ps : stats) {
                    String code = ps.getMaterialCode();
                    if (code == null || code.isBlank()) continue;
                    if (!map.containsKey(code)) {
                        MaterialOption opt = new MaterialOption();
                        opt.setMaterialCode(code);
                        opt.setMaterialName(ps.getSubMaterialName());
                        opt.setUnit(ps.getUnit());
                        opt.setProcessName(ps.getProcessName());
                        map.put(code, opt);
                    }
                }
            }
        }

        return Result.success(new ArrayList<>(map.values()));
    }

    @Data
    public static class MaterialOption {
        private String materialCode;
        private String materialName;
        private String unit;
        private String processName;
    }
}
