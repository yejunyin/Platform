package com.enterprise.brain.task.boxinbound.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.boxinbound.entity.MesBoxInbound;
import com.enterprise.brain.task.boxinbound.entity.MesBoxInboundDetail;
import com.enterprise.brain.task.boxinbound.service.BoxInboundPrintService;
import com.enterprise.brain.task.boxinbound.service.MesBoxInboundService;
import com.enterprise.brain.task.service.BartenderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * MES 生产订单逐箱绑箱入库 接口
 */
@RestController
@RequestMapping("/api/v1/box-inbound")
@Tag(name = "MES 按箱入库", description = "生产订单逐箱绑箱入库")
public class MesBoxInboundController {

    @Resource
    private MesBoxInboundService boxInboundService;

    @Resource
    private BoxInboundPrintService boxInboundPrintService;

    // ==================== 1. 查询生产订单 ====================

    @GetMapping("/order/query")
    @Operation(summary = "按生产订单号查询金蝶 PRD_MO")
    public Result<Map<String, Object>> queryProductionOrder(
            @RequestParam String productionNo) {
        return Result.success(boxInboundService.queryProductionOrder(productionNo));
    }

    // ==================== 2. 创建入库单 ====================

    @PostMapping("/create")
    @Operation(summary = "创建按箱入库单（按每箱数量自动拆分）")
    public Result<MesBoxInbound> create(
            @RequestParam String productionNo,
            @RequestParam BigDecimal boxQtyPer) {
        return Result.success(boxInboundService.createInbound(productionNo, boxQtyPer));
    }

    // ==================== 3. 绑箱 ====================

    @PostMapping("/{inboundId}/bind-box")
    @Operation(summary = "绑定料箱编码到装箱明细")
    public Result<MesBoxInboundDetail> bindBoxCode(
            @PathVariable Long inboundId,
            @RequestParam Integer boxNo,
            @RequestParam String boxCode) {
        return Result.success(boxInboundService.bindBoxCode(inboundId, boxNo, boxCode));
    }

    @PostMapping("/{inboundId}/bind-barcode")
    @Operation(summary = "更新条码")
    public Result<MesBoxInboundDetail> bindBarcode(
            @PathVariable Long inboundId,
            @RequestParam Integer boxNo,
            @RequestParam String barcode) {
        return Result.success(boxInboundService.bindBarcode(inboundId, boxNo, barcode));
    }

    @PostMapping("/{inboundId}/unbind/{boxNo}")
    @Operation(summary = "解绑料箱（清空料箱编码）")
    public Result<MesBoxInboundDetail> unbindBox(
            @PathVariable Long inboundId,
            @PathVariable Integer boxNo) {
        return Result.success(boxInboundService.unbindBox(inboundId, boxNo));
    }

    @PostMapping("/{inboundId}/batch-update")
    @Operation(summary = "批量更新装箱明细")
    public Result<Integer> batchUpdate(
            @PathVariable Long inboundId,
            @RequestBody List<Map<String, Object>> updates) {
        return Result.success(boxInboundService.batchUpdateDetail(inboundId, updates));
    }

    // ==================== 4. 推送 WMS（按箱推送） ====================

    @PostMapping("/{inboundId}/push/box/{boxNo}")
    @Operation(summary = "推送单个箱到 WMS")
    public Result<MesBoxInboundService.PushBoxResult> pushSingleBox(
            @PathVariable Long inboundId,
            @PathVariable Integer boxNo,
            @RequestParam String sourceLocation) {
        return Result.success(boxInboundService.pushSingleBox(inboundId, boxNo, sourceLocation));
    }

    @PostMapping("/{inboundId}/push/bound")
    @Operation(summary = "批量推送已绑定未推送的箱到 WMS")
    public Result<MesBoxInboundService.PushBoxResult> pushBoundBoxes(
            @PathVariable Long inboundId,
            @RequestParam String sourceLocation) {
        return Result.success(boxInboundService.pushBoundBoxes(inboundId, sourceLocation));
    }

    // ==================== 5. 查询 ====================

    @GetMapping("/page")
    @Operation(summary = "分页查询入库单列表")
    public Result<Page<MesBoxInbound>> page(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return Result.success(boxInboundService.page(pageNum, pageSize, status, keyword));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查入库单详情（带明细）")
    public Result<MesBoxInbound> getById(@PathVariable Long id) {
        return Result.success(boxInboundService.getById(id));
    }

    @GetMapping("/{inboundId}/details")
    @Operation(summary = "查入库单的装箱明细列表")
    public Result<List<MesBoxInboundDetail>> listDetails(@PathVariable Long inboundId) {
        return Result.success(boxInboundService.listDetails(inboundId));
    }

    // ==================== 6. BarTender 打印 ====================

    @PostMapping("/{id}/print-summary")
    @Operation(summary = "打印汇总标签（入库单头信息，一行一张）")
    public Result<BartenderService.PrintResult> printSummary(@PathVariable Long id) {
        return Result.success(boxInboundPrintService.printSummary(id));
    }

    /**
     * 打印明细标签（每行一个箱一张标签）
     * 可选 body: { "boxNos": [1, 3, 5] } —— 指定箱序号；不传则打印全部
     */
    @PostMapping("/{id}/print-detail")
    @Operation(summary = "打印明细标签（每行一个箱，可指定 boxNos 或打印全部）")
    public Result<BartenderService.PrintResult> printDetail(
            @PathVariable Long id,
            @RequestBody(required = false) java.util.Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<Integer> boxNos = null;
        if (body != null && body.get("boxNos") != null) {
            Object raw = body.get("boxNos");
            if (raw instanceof List) {
                boxNos = new ArrayList<>();
                for (Object o : (List<?>) raw) {
                    if (o instanceof Number) boxNos.add(((Number) o).intValue());
                }
            }
        }
        return Result.success(boxInboundPrintService.printDetail(id, boxNos));
    }
}
