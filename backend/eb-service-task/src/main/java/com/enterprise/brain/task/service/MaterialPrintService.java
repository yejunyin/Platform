package com.enterprise.brain.task.service;

import com.enterprise.brain.task.config.MaterialProperties;
import com.enterprise.brain.task.entity.DbMaterialCall;
import com.enterprise.brain.task.entity.DbMaterialCallBatch;
import com.enterprise.brain.task.entity.DbMaterialCallItem;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 退料单标签打印服务（对接 BarTender Integration API）
 *
 * CSV 组装由本类负责，BTXML/HTTP/响应解析 统一委托给 BartenderService
 */
@Slf4j
@Service
public class MaterialPrintService {

    private static final DateTimeFormatter FMT_PRINT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FMT_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** TextData CSV 列名（顺序必须与 BarTender 标签模板字段对应） */
    private static final String CSV_HEADER = "kInOrgId,erpOrderCode,conveyDate,productionUnits,"
            + "materialCode,materialName,erpAuxProp,batchNumber,materailQuantity,"
            + "machCode,indexstr,printDate,qrCode,reportOrderErpCode";

    private static final String LOG_TAG = "退料单打印";

    @Resource
    private MaterialProperties materialProperties;
    @Resource
    private KingdeeService kingdeeService;
    @Resource
    private BartenderService bartenderService;

    /**
     * 组装打印数据并同步调用打印机（可直接在事务外调用，不阻塞主流程）
     */
    public PrintResult printReturnLabels(DbMaterialCall call,
                                         List<DbMaterialCallItem> items,
                                         List<DbMaterialCallBatch> batches) {
        MaterialProperties.Print cfg = materialProperties.getPrint();
        if (!cfg.isEnabled()) {
            log.info("[{}] 打印开关关闭，跳过。callNo={}", LOG_TAG, call.getCallNo());
            return new PrintResult(true, "打印开关已关闭", null);
        }
        if (batches == null || batches.isEmpty()) {
            log.warn("[{}] 无批次数据，跳过。callNo={}", LOG_TAG, call.getCallNo());
            return new PrintResult(false, "无批次数据，无法生成打印任务", null);
        }

        // 预查生产订单 → 生产组织（PRD_MO.FPrdOrgId.FNumber），多订单批量查一次即可
        java.util.Map<String, String> orderOrgMap = buildOrderOrgMap(items);

        // 按 item 分组，计算每个 item 组内批次序号（indexstr）
        String csv = buildCsv(call, items, batches, orderOrgMap);

        String jobName = cfg.getJobName();
        BartenderService.PrintResult br = bartenderService.submit(
                cfg.getUrl(), jobName, cfg.getPrinter(), cfg.getFormat(), cfg.getCopies(), csv, LOG_TAG);
        // BartenderService → 本类 DTO 转换（保留本类历史对外 API 兼容）
        return new PrintResult(br.isSuccess(), br.getMessage(), br.getRawResponse());
    }

    /**
     * 异步打印（不阻塞主事务）
     */
    @Async
    public void printReturnLabelsAsync(DbMaterialCall call,
                                       List<DbMaterialCallItem> items,
                                       List<DbMaterialCallBatch> batches) {
        try {
            printReturnLabels(call, items, batches);
        } catch (Exception e) {
            log.error("[{}] 异步打印异常: callNo={}", LOG_TAG, call.getCallNo(), e);
        }
    }

    // ==================================================================
    // CSV 组装逻辑
    // ==================================================================

    /**
     * 构建 CSV TextData（含 header + 每行 batch 数据）
     * indexstr 规则：按 item 分组，组内从 1 开始 → 1-1, 1-2, 1-3, 2-1 ...
     */
    private String buildCsv(DbMaterialCall call,
                            List<DbMaterialCallItem> items,
                            List<DbMaterialCallBatch> batches,
                            java.util.Map<String, String> orderOrgMap) {
        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER).append('\n');

        java.util.Map<String, DbMaterialCallItem> itemMap = items.stream()
                .collect(Collectors.toMap(DbMaterialCallItem::getId, i -> i, (a, b) -> a));

        java.util.Map<String, List<DbMaterialCallBatch>> byItemId = batches.stream()
                .filter(b -> b.getCallItemId() != null)
                .collect(Collectors.groupingBy(DbMaterialCallBatch::getCallItemId));

        int itemSeq = 0;
        for (DbMaterialCallItem item : items) {
            List<DbMaterialCallBatch> group = byItemId.getOrDefault(item.getId(), new ArrayList<>());
            if (group.isEmpty()) continue;
            itemSeq++;
            int batchSeq = 0;
            for (DbMaterialCallBatch b : group) {
                batchSeq++;
                String indexStr = itemSeq + "-" + batchSeq;
                sb.append(buildCsvLine(call, item, b, indexStr, orderOrgMap)).append('\n');
            }
        }
        return sb.toString();
    }

    /** 单行 CSV 字段组装（顺序与 CSV_HEADER 严格对齐） */
    private String buildCsvLine(DbMaterialCall call, DbMaterialCallItem item,
                                DbMaterialCallBatch b, String indexStr,
                                java.util.Map<String, String> orderOrgMap) {
        String orderCode = nvl(item.getOrderCode(), call.getErpOrderNo(), "");

        String prdOrgId = orderCode != null && !orderCode.isEmpty()
                ? orderOrgMap.getOrDefault(orderCode, nvl(call.getForg(), ""))
                : nvl(call.getForg(), "");

        String conveyDate = call.getAuditTime() != null
                ? call.getAuditTime().format(FMT_DATE)
                : (call.getCreateTime() != null ? call.getCreateTime().format(FMT_DATE) : "");

        String printDate = java.time.LocalDateTime.now().format(FMT_PRINT);

        String mtono = nvl(call.getApplicantName(), "");

        String[] fields = new String[]{
                prdOrgId,
                orderCode,
                conveyDate,
                "空",
                nvl(item.getMaterialCode(), ""),
                nvl(item.getMaterialName(), ""),
                nvl(item.getSpec(), ""),
                mtono,
                scale2(b.getQty()),
                "空",
                indexStr,
                printDate,
                item.getMaterialCode(),
                call.getErpOrderNo(),
        };
        return String.join(",", fields);
    }

    /** 预查生产订单 → 生产组织（PRD_MO.FPrdOrgId.FNumber） */
    private java.util.Map<String, String> buildOrderOrgMap(List<DbMaterialCallItem> items) {
        java.util.Map<String, String> result = new java.util.HashMap<>();
        if (items == null || items.isEmpty()) return result;
        java.util.LinkedHashSet<String> orderCodes = new java.util.LinkedHashSet<>();
        for (DbMaterialCallItem it : items) {
            if (it.getOrderCode() != null && !it.getOrderCode().isEmpty()) orderCodes.add(it.getOrderCode());
        }
        if (orderCodes.isEmpty()) return result;
        try {
            for (String code : orderCodes) {
                KingdeeService.MoInfo info = kingdeeService.queryMoByBillNo(code);
                if (info != null && info.getPrdOrgNumber() != null) {
                    result.put(code, info.getPrdOrgNumber());
                }
            }
        } catch (Exception e) {
            log.warn("[{}] 查生产订单组织失败，FPrdOrgId 将回退 call.forg. err={}", LOG_TAG, e.getMessage());
        }
        return result;
    }

    private static String nvl(String s, String... fallbacks) {
        if (s != null && !s.isEmpty()) return s;
        for (String f : fallbacks) {
            if (f != null && !f.isEmpty()) return f;
        }
        return "";
    }

    private static String scale2(BigDecimal qty) {
        if (qty == null) return "";
        return qty.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    // ==================================================================
    // 返回值 DTO（保留历史对外 API 兼容）
    // ==================================================================

    public static class PrintResult {
        private final boolean success;
        private final String message;
        private final String rawResponse;

        public PrintResult(boolean success, String message, String rawResponse) {
            this.success = success;
            this.message = message;
            this.rawResponse = rawResponse;
        }

        public boolean isSuccess() { return success; }
        public String getMessage() { return message; }
        public String getRawResponse() { return rawResponse; }

        @Override
        public String toString() {
            return "PrintResult{success=" + success + ", msg='" + message + "'}";
        }
    }
}
