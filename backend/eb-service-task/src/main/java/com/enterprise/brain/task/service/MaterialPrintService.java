package com.enterprise.brain.task.service;

import com.enterprise.brain.task.config.MaterialProperties;
import com.enterprise.brain.task.entity.DbMaterialCall;
import com.enterprise.brain.task.entity.DbMaterialCallBatch;
import com.enterprise.brain.task.entity.DbMaterialCallItem;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
/**
 * 退料单标签打印服务（对接 BarTender Integration API）
 */
@Slf4j
@Service
public class MaterialPrintService {

    private static final DateTimeFormatter FMT_PRINT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FMT_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** TextData CSV 列名（顺序必须与 BarTender 标签模板字段对应） */
    private static final String CSV_HEADER = "FPrdOrgId,erpOrderCode,conveyDate,productionUnits,"
            + "materialCode,materialName,erpAuxProp,mtono,materailQuantity,"
            + "machCode,indexstr,printDate,qrCode";

    @Resource
    private MaterialProperties materialProperties;
    @Resource
    private RestTemplate restTemplate;

    /**
     * 组装打印数据并同步调用打印机（可直接在事务外调用，不阻塞主流程）
     *
     * @return 打印机原始响应（非 null 表示 HTTP 成功；内容由 BarTender 输出）
     */
    public PrintResult printReturnLabels(DbMaterialCall call,
                                         List<DbMaterialCallItem> items,
                                         List<DbMaterialCallBatch> batches) {
        MaterialProperties.Print cfg = materialProperties.getPrint();
        if (!cfg.isEnabled()) {
            log.info("[打印] 打印开关关闭，跳过。callNo={}", call.getCallNo());
            return new PrintResult(true, "打印开关已关闭", null);
        }
        if (batches == null || batches.isEmpty()) {
            log.warn("[打印] 无批次数据，跳过。callNo={}", call.getCallNo());
            return new PrintResult(false, "无批次数据，无法生成打印任务", null);
        }

        // 按 item 分组，计算每个 item 组内批次序号（indexstr）
        String csv = buildCsv(call, items, batches);
        String xml = buildXml(call, cfg, csv);

        log.info("[打印] 提交 BarTender 任务: callNo={}, url={}, 行数={}",
                call.getCallNo(), cfg.getUrl(), batches.size());
        log.debug("[打印] XML:\n{}", xml);

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_XML);
            HttpEntity<String> entity = new HttpEntity<>(xml, headers);
            ResponseEntity<String> resp = restTemplate.postForEntity(cfg.getUrl(), entity, String.class);
            String body = resp.getBody();
            log.info("[打印] BarTender 响应: callNo={}, status={}, body={}",
                    call.getCallNo(), resp.getStatusCode(), body);
            return new PrintResult(resp.getStatusCode().is2xxSuccessful(),
                    body == null ? resp.getStatusCode().toString() : body, body);
        } catch (Exception e) {
            log.error("[打印] BarTender 调用失败: callNo={}, err={}", call.getCallNo(), e.getMessage(), e);
            return new PrintResult(false, "打印机接口异常: " + e.getMessage(), null);
        }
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
            log.error("[打印-异步] 异常: callNo={}", call.getCallNo(), e);
        }
    }

    // ==================================================================
    // 组装逻辑
    // ==================================================================

    /**
     * 构建 CSV TextData（含 header + 每行 batch 数据）
     * indexstr 规则：按 item 分组，组内从 1 开始 → 1-1, 1-2, 1-3, 2-1 ...
     */
    private String buildCsv(DbMaterialCall call,
                            List<DbMaterialCallItem> items,
                            List<DbMaterialCallBatch> batches) {
        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER).append('\n');

        // 构建 itemId -> item 的 map
        java.util.Map<String, DbMaterialCallItem> itemMap = items.stream()
                .collect(Collectors.toMap(DbMaterialCallItem::getId, i -> i, (a, b) -> a));

        // 按 callItemId 分组 batches
        java.util.Map<String, List<DbMaterialCallBatch>> byItemId = batches.stream()
                .filter(b -> b.getCallItemId() != null)
                .collect(Collectors.groupingBy(DbMaterialCallBatch::getCallItemId));

        // 按 items 的顺序遍历，保证 indexstr 的 item 序号稳定
        int itemSeq = 0;
        for (DbMaterialCallItem item : items) {
            List<DbMaterialCallBatch> group = byItemId.getOrDefault(item.getId(), new ArrayList<>());
            if (group.isEmpty()) continue;
            itemSeq++;
            int batchSeq = 0;
            for (DbMaterialCallBatch b : group) {
                batchSeq++;
                String indexStr = itemSeq + "-" + batchSeq;
                sb.append(buildCsvLine(call, item, b, indexStr)).append('\n');
            }
        }

        return sb.toString();
    }

    /** 单行 CSV 字段组装（顺序与 CSV_HEADER 严格对齐） */
    private String buildCsvLine(DbMaterialCall call, DbMaterialCallItem item,
                                DbMaterialCallBatch b, String indexStr) {
        // 生产订单号优先取 item.orderCode，没有再回退到 call 本身
        String orderCode = nvl(item.getOrderCode(), call.getErpOrderNo(), "");

        // 审核日期 conveyDate：用 auditTime，空则 createTime
        String conveyDate = call.getAuditTime() != null
                ? call.getAuditTime().format(FMT_DATE)
                : (call.getCreateTime() != null ? call.getCreateTime().format(FMT_DATE) : "");

        // 当前时间作为 printDate
        String printDate = java.time.LocalDateTime.now().format(FMT_PRINT);

        // qrCode：callNo + batchNo（二维码通常可扫码溯源）
        String qrCode = (call.getCallNo() != null ? call.getCallNo() : "")
                + "_" + (b.getBatchNo() != null ? b.getBatchNo() : "");

        // mtono（退料人姓名）：复用此列名给模板零改动
        String mtono = nvl(call.getApplicantName(), "");

        String[] fields = new String[]{
                nvl(call.getForg(), ""),                         // FPrdOrgId
                orderCode,                                       // erpOrderCode
                conveyDate,                                      // conveyDate
                "",                                              // productionUnits (未使用)
                nvl(item.getMaterialCode(), ""),                 // materialCode
                nvl(item.getMaterialName(), ""),                 // materialName
                nvl(item.getSpec(), ""),                         // erpAuxProp (规格作为辅属性)
                mtono,                                           // mtono ← 退料人姓名（复用列名，模板零调整）
                scale2(b.getQty()),                              // materailQuantity
                "",                                              // machCode (产线/机器, 未使用)
                indexStr,                                        // indexstr
                printDate,                                       // printDate
                qrCode                                           // qrCode
        };
        return String.join(",", fields);
    }

    private String buildXml(DbMaterialCall call, MaterialProperties.Print cfg, String csv) {
        String jobName = cfg.getJobNamePrefix() + (call.getCallNo() != null ? call.getCallNo() : "unknown");
        String printer = cfg.getPrinter();
        String format = cfg.getFormat();
        int copies = cfg.getCopies();

        // XML 构造：TextData 内部放 CDATA，注意换行缩进要和用户示例一致
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        xml.append("<XMLScript Version=\"2.0\">\n");
        xml.append("  <Command>\n");
        xml.append("    <Print JobName=\"").append(escapeAttr(jobName))
                .append("\" SaveAfterPrintCondition=\"IfSerialized\">\n");
        xml.append("      <PrintSetup>\n");
        xml.append("        <IdenticalCopiesOfLabel>").append(copies).append("</IdenticalCopiesOfLabel>\n");
        xml.append("        <Printer>").append(escapeText(printer)).append("</Printer>\n");
        xml.append("      </PrintSetup>\n");
        xml.append("      <Format SaveAtEndOfJob=\"true\">").append(escapeText(format)).append("</Format>\n");
        xml.append("      <RecordSet Type=\"btTextFile\" AddIfNone=\"true\" Name=\"").append(call.getCallNo()).append("\">\n");
        xml.append("        <Delimitation>btDelimMixedQuoteAndComma</Delimitation>\n");
        xml.append("        <UseFieldNamesFromFirstRecord>true</UseFieldNamesFromFirstRecord>\n");
        xml.append("        <TextData>\n");
        xml.append("          <![CDATA[\n");
        // csv 末尾可能已带换行，直接放入
        xml.append(csv);
        xml.append("          ]]>\n");
        xml.append("        </TextData>\n");
        xml.append("      </RecordSet>\n");
        xml.append("    </Print>\n");
        xml.append("  </Command>\n");
        xml.append("</XMLScript>");
        return xml.toString();
    }

    // ==================================================================
    // 小工具
    // ==================================================================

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

    /** XML 属性里的 & < > 转义 */
    private static String escapeAttr(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    /** XML 文本节点里的 & < > 转义（CDATA 内部不需要，但格式/打印机名来自外部时保险起见） */
    private static String escapeText(String s) {
        return escapeAttr(s);
    }

    // ==================================================================
    // 返回值 DTO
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
