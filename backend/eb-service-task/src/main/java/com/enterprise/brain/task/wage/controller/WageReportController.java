package com.enterprise.brain.task.wage.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.wage.dto.PageVO;
import com.enterprise.brain.task.wage.dto.WageReportRowVO;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.entity.WageReportDone;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.enterprise.brain.task.wage.mapper.WageReportDoneMapper;
import com.enterprise.brain.task.wage.service.KingdeeWageService;
import com.enterprise.brain.task.wage.service.WageReportService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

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
    @Resource
    private WagePayStatMapper payStatMapper;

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
     * 历史报工记录分页查询（附带物料编码/名称聚合信息）
     * @param createDate 可选，按创建日期（yyyy-MM-dd）筛选当天记录
     */
    @GetMapping("/history")
    public Result<PageVO<WageReportDone>> history(@RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) String createDate,
                                                  @RequestParam(defaultValue = "1") int pageNum,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        LambdaQueryWrapper<WageReportDone> wrapper = new LambdaQueryWrapper<WageReportDone>()
                .orderByDesc(WageReportDone::getCreateTime);
        if (keyword != null && !keyword.trim().isEmpty()) {
            wrapper.like(WageReportDone::getBillNo, keyword.trim());
        }
        if (createDate != null && !createDate.trim().isEmpty()) {
            java.time.LocalDate d = java.time.LocalDate.parse(createDate.trim());
            java.time.LocalDateTime start = d.atStartOfDay();
            java.time.LocalDateTime end = d.plusDays(1).atStartOfDay();
            wrapper.ge(WageReportDone::getCreateTime, start)
                   .lt(WageReportDone::getCreateTime, end);
        }
        List<WageReportDone> all = reportDoneMapper.selectList(wrapper);

        // 分页切片（PageVO.of 内部已处理，但我们需要先聚合物料，所以手动分页）
        PageVO<WageReportDone> page = PageVO.of(all, pageNum, pageSize);

        // 批量查物料信息：taskNo IN (billNo1, billNo2, ...)
        List<String> billNos = page.getList().stream()
                .map(WageReportDone::getBillNo)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());

        if (!billNos.isEmpty()) {
            LambdaQueryWrapper<WagePayStat> psWrapper = new LambdaQueryWrapper<WagePayStat>()
                    .in(WagePayStat::getTaskNo, billNos)
                    .select(WagePayStat::getTaskNo, WagePayStat::getMaterialCode,
                            WagePayStat::getSubMaterialName, WagePayStat::getQty);
            List<WagePayStat> stats = payStatMapper.selectList(psWrapper);

            // 按 taskNo 分组 → 去重收集 materialCode / subMaterialName / qty（保持首次出现顺序）
            Map<String, List<WagePayStat>> byBillNo = stats.stream()
                    .collect(Collectors.groupingBy(WagePayStat::getTaskNo));

            for (WageReportDone done : page.getList()) {
                List<WagePayStat> related = byBillNo.get(done.getBillNo());
                if (related == null || related.isEmpty()) continue;

                // 保持 code 与 name / qty 一一对应：按 code 去重，保留首次出现的数量
                Map<String, Object[]> codeToInfo = new LinkedHashMap<>();
                for (WagePayStat ps : related) {
                    String code = ps.getMaterialCode();
                    if (code != null && !code.isBlank() && !codeToInfo.containsKey(code)) {
                        codeToInfo.put(code, new Object[]{
                                ps.getSubMaterialName(),
                                ps.getQty() != null ? ps.getQty() : java.math.BigDecimal.ZERO
                        });
                    }
                }
                List<String> codes = new ArrayList<>();
                List<String> names = new ArrayList<>();
                List<java.math.BigDecimal> qtys = new ArrayList<>();
                for (Map.Entry<String, Object[]> e : codeToInfo.entrySet()) {
                    codes.add(e.getKey());
                    names.add((String) e.getValue()[0]);
                    qtys.add((java.math.BigDecimal) e.getValue()[1]);
                }
                done.setMaterialCodes(codes);
                done.setMaterialNames(names);
                done.setMaterialQtys(qtys);
            }
        }

        return Result.success(page);
    }
}
