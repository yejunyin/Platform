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
    private static final String CSV_HEADER = "kInOrgId,erpOrderCode,conveyDate,productionUnits,"
            + "materialCode,materialName,erpAuxProp,batchNumber,materailQuantity,"
            + "machCode,indexstr,printDate,qrCode,reportOrderErpCode";

    @Resource
    private MaterialProperties materialProperties;
    @Resource
    private RestTemplate restTemplate;
    @Resource
    private KingdeeService kingdeeService;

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

        // 预查生产订单 → 生产组织（PRD_MO.FPrdOrgId.FNumber），多订单批量查一次即可
        java.util.Map<String, String> orderOrgMap = buildOrderOrgMap(items);

        // 按 item 分组，计算每个 item 组内批次序号（indexstr）
        String csv = buildCsv(call, items, batches, orderOrgMap);
        String xml = buildXml(call, cfg, csv);

        log.info("[打印] 提交 BarTender 任务: callNo={}, url={}, 行数={}",
                call.getCallNo(), cfg.getUrl(), batches.size());
        log.debug("[打印] XML:\n{}", xml);

        try {
            // ① 请求体显式 UTF-8（MediaType.APPLICATION_XML 默认 ISO-8859-1 会把中文路径变成 ???）
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(new MediaType("application", "xml", java.nio.charset.StandardCharsets.UTF_8));
            headers.setAccept(List.of(new MediaType("application", "xml", java.nio.charset.StandardCharsets.UTF_8)));
            HttpEntity<String> entity = new HttpEntity<>(xml, headers);

            // ② 用 byte[] 绕开 StringHttpMessageConverter 对 charset 的猜测：
            //    Spring 默认按 Content-Type charset 解，BarTender Integration 返回的 XML 头里
            //    要么没 charset 要么不是 UTF-8，会导致中文乱码；这里强制用 UTF-8 解原始字节
            ResponseEntity<byte[]> resp = restTemplate.exchange(
                    cfg.getUrl(), org.springframework.http.HttpMethod.POST, entity, byte[].class);
            String body = resp.getBody() == null ? ""
                    : new String(resp.getBody(), java.nio.charset.StandardCharsets.UTF_8);

            log.info("[打印] BarTender 响应: callNo={}, httpStatus={}",
                    call.getCallNo(), resp.getStatusCode());
            log.debug("[打印] BarTender body: {}", body);

            return parseBarTenderResponse(body, call.getCallNo());
        } catch (Exception e) {
            log.error("[打印] BarTender 调用异常: callNo={}, err={}", call.getCallNo(), e.getMessage(), e);
            return new PrintResult(false, "打印机接口异常: " + e.getMessage(), null);
        }
    }

    /**
     * 解析 BarTender Integration API 响应，区分业务成功/失败。
     *
     * 成功示例:
     *   <Response><Command><Print JobLastStatus="Queued" JobCompleted="true">
     *     <JobStatus Completed="true"><LastStatus>Queued</LastStatus></JobStatus>
     *   </Print></Command></Response>
     *
     * 失败示例 (文本):
     *   Failed to run the '执行 BTXML 脚本' action. Details: BarTender 文档 ... .btw 不存在或无法访问
     * 失败示例 (XML):
     *   <Response>...<Print JobLastStatus="Failed" ...>
     */
    private PrintResult parseBarTenderResponse(String body, String callNo) {
        if (body == null || body.isBlank()) {
            return new PrintResult(false, "BarTender 返回空响应", body);
        }
        // 常见失败关键词（中英双语兜底）
        String bodyTrim = body.trim();
        boolean failedByKeyword = bodyTrim.toLowerCase().contains("failed")
                || bodyTrim.contains("失败")
                || bodyTrim.contains("无法访问")
                || bodyTrim.contains("不存在");
        // XML 路径: Print@JobLastStatus != Queued / Print@JobCompleted 应存在
        String jobLastStatus = extractAttr(bodyTrim, "Print", "JobLastStatus");
        String jobCompleted = extractAttr(bodyTrim, "Print", "JobCompleted");
        String lastStatus = extractTag(bodyTrim, "LastStatus");

        boolean success;
        String message;
        if (jobLastStatus != null) {
            // 走 XML 结构化判断
            boolean queuedOrSending = "Queued".equalsIgnoreCase(jobLastStatus)
                    || "Sending".equalsIgnoreCase(jobLastStatus)
                    || "Printing".equalsIgnoreCase(jobLastStatus)
                    || "Printed".equalsIgnoreCase(jobLastStatus);
            success = queuedOrSending;
            message = success
                    ? ("打印任务已发送 (JobLastStatus=" + jobLastStatus + ")")
                    : ("BarTender 打印失败: JobLastStatus=" + jobLastStatus
                            + (lastStatus != null ? ", LastStatus=" + lastStatus : ""));
        } else if (!failedByKeyword) {
            success = true;
            message = "打印任务已发送 (HTTP 200, 无失败关键词)";
        } else {
            success = false;
            // 取 Details 后面那句
            int detailsIdx = bodyTrim.indexOf("Details:");
            if (detailsIdx < 0) detailsIdx = bodyTrim.indexOf("详情:");
            message = detailsIdx >= 0
                    ? bodyTrim.substring(Math.min(detailsIdx + 8, bodyTrim.length())).trim()
                    : bodyTrim.length() > 200 ? bodyTrim.substring(0, 200) + "..." : bodyTrim;
        }

        log.info("[打印] 结果判定: callNo={}, success={}, message={}", callNo, success, message);
        return new PrintResult(success, message, body);
    }

    /** 从 XML 字符串里提取某标签某属性值（不引入 XML 解析依赖，轻量匹配） */
    private static String extractAttr(String xml, String tag, String attr) {
        String pattern = "<" + tag + "\\b[^>]*\\b" + attr + "=\"([^\"]+)\"";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(pattern).matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    /** 从 XML 字符串里提取标签文本（<Tag>xxx</Tag>） */
    private static String extractTag(String xml, String tag) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<" + tag + ">([^<]*)</" + tag + ">", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(xml);
        return m.find() ? m.group(1).trim() : null;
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
     *
     * @param orderOrgMap key=orderCode, value=PRD_MO.FPrdOrgId.FNumber
     */
    private String buildCsv(DbMaterialCall call,
                            List<DbMaterialCallItem> items,
                            List<DbMaterialCallBatch> batches,
                            java.util.Map<String, String> orderOrgMap) {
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
                sb.append(buildCsvLine(call, item, b, indexStr, orderOrgMap)).append('\n');
            }
        }

        return sb.toString();
    }

    /** 单行 CSV 字段组装（顺序与 CSV_HEADER 严格对齐） */
    private String buildCsvLine(DbMaterialCall call, DbMaterialCallItem item,
                                DbMaterialCallBatch b, String indexStr,
                                java.util.Map<String, String> orderOrgMap) {
        // 生产订单号优先取 item.orderCode，没有再回退到 call 本身
        String orderCode = nvl(item.getOrderCode(), call.getErpOrderNo(), "");

        // FPrdOrgId：生产组织从金蝶 PRD_MO.FPrdOrgId.FNumber 取，查不到兜底 call.forg
        String prdOrgId = orderCode != null && !orderCode.isEmpty()
                ? orderOrgMap.getOrDefault(orderCode, nvl(call.getForg(), ""))
                : nvl(call.getForg(), "");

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
                prdOrgId,                                        // FPrdOrgId ← PRD_MO.FPrdOrgId.FNumber
                orderCode,                                       // erpOrderCode
                conveyDate,                                      // conveyDate
                "空",                                              // productionUnits (未使用)
                nvl(item.getMaterialCode(), ""),                 // materialCode
                nvl(item.getMaterialName(), ""),                 // materialName
                nvl(item.getSpec(), ""),                         // erpAuxProp (规格作为辅属性)
                mtono,                                           // mtono ← 退料人姓名
                scale2(b.getQty()),                              // materailQuantity
                "空",                                              // machCode (产线/机器, 未使用)
                indexStr,                                        // indexstr
                printDate,                                       // printDate
                item.getMaterialCode(),                                           // qrCode
                call.getErpOrderNo(),                                           // reportOrderErpCode
        };
        return String.join(",", fields);
    }

    /** 预查生产订单 → 生产组织（PRD_MO.FPrdOrgId.FNumber），多订单一次查完 */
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
            log.warn("[打印] 查生产订单组织失败，FPrdOrgId 将回退 call.forg. err={}", e.getMessage());
        }
        return result;
    }

    private String buildXml(DbMaterialCall call, MaterialProperties.Print cfg, String csv) {
        String jobName = "EmployeeList";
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
        xml.append("      <RecordSet Type=\"btTextFile\" AddIfNone=\"true\" Name=\"test\">\n");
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
        //System.out.println(xml.toString());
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
