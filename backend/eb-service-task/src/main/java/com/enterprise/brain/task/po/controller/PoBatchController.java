package com.enterprise.brain.task.po.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.po.support.PoTraceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 采购下单 PO 模块 —— 面向 Skill 包的 REST 接口（全部 stub，字段对齐 mock_backend.py）。
 * <p>真实金蝶集成就绪后，把各方法里 buildStub* 的调用换成 KingdeeBillClient 即可，
 * 接口契约完全不变，Skill 包零改动。</p>
 */
@RestController
@RequestMapping("/api/v1")
@Slf4j
public class PoBatchController {

    private static final String MOCK_TODAY = LocalDate.now().toString();

    // ====================== 步骤 1 · 查询申请单 ======================
    // GET /api/v1/requisitions 已在 PoRequisitionController.java 实现

    // ====================== 步骤 2 · 建批次 + 比价 ======================

    /** POST /api/v1/batches — 建批次（快照 + claim） */
    @PostMapping("/batches")
    public Result<Map<String, Object>> createBatch(@RequestBody Map<String, Object> body) {
        PoTraceContext.Request ctx = PoTraceContext.get();
        log.info("[PO] POST /batches traceId={}", ctx == null ? "-" : ctx.traceId());

        List<String> reqBillNos = toList(body.get("reqBillNos"));
        int months = toInt(body.get("months"), 12);

        Map<String, Object> result = new LinkedHashMap<>();
        String batchNo = "PO-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-001";
        result.put("batchNo", batchNo);
        result.put("status", "CREATED");
        result.put("reqBillNos", reqBillNos);
        result.put("createdAt", LocalDateTime.now().toString().replace("T", " ").substring(0, 19));
        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    /** GET /api/v1/batches — 批次列表（resolve_batch_no 用） */
    @GetMapping("/batches")
    public Result<Map<String, Object>> listBatches(
            @RequestParam(defaultValue = "false") boolean openOnly,
            @RequestParam(defaultValue = "5") int limit) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("batchNo", "PO-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-001");
        one.put("status", "COMPARED");
        one.put("reqCount", 5);
        one.put("createdAt", LocalDateTime.now().toString().replace("T", " ").substring(0, 19));
        items.add(one);
        result.put("items", items);
        result.put("total", items.size());
        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    /** POST /api/v1/batches/{batchNo}/compare — 比价 + 自动定商 */
    @PostMapping("/batches/{batchNo}/compare")
    public Result<Map<String, Object>> compare(@PathVariable String batchNo) {
        PoTraceContext.Request ctx = PoTraceContext.get();
        log.info("[PO] POST /batches/{}/compare traceId={}", batchNo, ctx == null ? "-" : ctx.traceId());

        Map<String, Object> result = buildCompareStub(batchNo);
        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    /** GET /api/v1/batches/{batchNo}/compare — 重获取比价结果 */
    @GetMapping("/batches/{batchNo}/compare")
    public Result<Map<String, Object>> getCompare(@PathVariable String batchNo) {
        PoTraceContext.Request ctx = PoTraceContext.get();
        Map<String, Object> result = buildCompareStub(batchNo);
        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== 步骤 3 · 人工补充供应商 ======================

    /** POST /api/v1/batches/{batchNo}/decisions — 决策（人工补商 / override） */
    @PostMapping("/batches/{batchNo}/decisions")
    public Result<Map<String, Object>> decisions(
            @PathVariable String batchNo,
            @RequestBody Map<String, Object> body) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        log.info("[PO] POST /batches/{}/decisions body={}", batchNo, body);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchNo", batchNo);
        result.put("status", "COMPARED");
        result.put("decided", body.getOrDefault("materialCode", ""));
        result.put("warnings", List.of());
        result.put("tokenExpiresAt", LocalDateTime.now().plusHours(2).toString().replace("T", " ").substring(0, 19));

        // 如果请求里带 override，返回 VALIDATION_ALREADY_DECIDED 让脚本提示用户二次确认
        if (Boolean.TRUE.equals(body.get("override"))) {
            // 已自动定商被 override → 重新走比价（简化 stub：直接成功）
            result.put("message", "已重新按 override 生效");
        }
        if (Boolean.TRUE.equals(body.get("ackDeviation"))) {
            result.put("message", "偏离告警已确认，决策生效");
        }

        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== 步骤 4 · 生成下单预案 ======================

    /** POST /api/v1/batches/{batchNo}/plan — 生成下单预案（dryRun 参数） */
    @PostMapping("/batches/{batchNo}/plan")
    public Result<Map<String, Object>> plan(
            @PathVariable String batchNo,
            @RequestBody Map<String, Object> body) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        boolean dryRun = Boolean.TRUE.equals(body.get("dryRun"));
        log.info("[PO] POST /batches/{}/plan dryRun={}", batchNo, dryRun);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchNo", batchNo);
        result.put("status", "PLANNED");
        result.put("planHash", "h_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        result.put("confirmToken", "tk_" + UUID.randomUUID().toString().replace("-", "").substring(0, 32));
        result.put("tokenExpiresAt", LocalDateTime.now().plusMinutes(30).toString().replace("T", " ").substring(0, 19));
        result.put("dryRun", dryRun);

        List<Map<String, Object>> orders = new ArrayList<>();
        orders.add(buildStubOrder(batchNo + "-PO001", "华东金属材料有限公司", 100 + 250 + 60,
                BigDecimal.valueOf(18500), BigDecimal.valueOf(24050), "2026-10-25", "2026-12-20", "合单：同一供应商且物料相同"));
        orders.add(buildStubOrder(batchNo + "-PO002", "恒信密封件厂", 80,
                BigDecimal.valueOf(3200), BigDecimal.valueOf(3200), "2026-10-30", "2026-10-30", null));
        orders.add(buildStubOrder(batchNo + "-PO003", "精工轴承股份有限公司", 50,
                BigDecimal.valueOf(7500), BigDecimal.valueOf(8625), "2026-11-02", "2026-11-02", null));
        result.put("orders", orders);

        // 汇总
        BigDecimal totalNet = orders.stream().map(o -> (BigDecimal) o.get("netAmount")).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalTax = orders.stream().map(o -> (BigDecimal) o.get("taxTotal")).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("orderCount", orders.size());
        summary.put("netAmount", totalNet);
        summary.put("taxTotal", totalTax);
        summary.put("taxRatePct", 13);
        result.put("summary", summary);

        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== 步骤 5 · 确认后下单（唯一写操作） ======================

    /** POST /api/v1/batches/{batchNo}/submit — 下单（唯一 ERP 写操作，带 confirmToken） */
    @PostMapping("/batches/{batchNo}/submit")
    public Result<Map<String, Object>> submit(
            @PathVariable String batchNo,
            @RequestBody Map<String, Object> body) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        String confirmToken = (String) body.get("confirmToken");
        boolean dryRun = Boolean.TRUE.equals(body.get("dryRun"));
        log.info("[PO] POST /batches/{}/submit confirmToken={} dryRun={}", batchNo, confirmToken, dryRun);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchNo", batchNo);
        result.put("dryRun", dryRun);

        if (dryRun) {
            result.put("status", "DRY_RUN");
            result.put("dryRunMessage", "演练模式未调用 ERP，令牌已消耗");
            List<String> planNos = List.of(batchNo + "-PO001", batchNo + "-PO002", batchNo + "-PO003");
            result.put("planNos", planNos);
            result.put("erpBillNos", List.of());
            return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
        }

        result.put("status", "SUBMITTED");
        result.put("confirmTokenConsumed", true);
        List<String> planNos = List.of(batchNo + "-PO001", batchNo + "-PO002", batchNo + "-PO003");
        List<String> erpBillNos = List.of("POK326001", "POK326002", "POK326003");
        result.put("planNos", planNos);
        result.put("erpBillNos", erpBillNos);
        result.put("submittedAt", LocalDateTime.now().toString().replace("T", " ").substring(0, 19));

        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== 步骤 6 · 报表 ======================

    /** GET /api/v1/batches/{batchNo}/report — 出具 Markdown 报表 */
    @GetMapping("/batches/{batchNo}/report")
    public Result<Map<String, Object>> report(
            @PathVariable String batchNo,
            @RequestParam(defaultValue = "md") String format,
            @RequestParam(defaultValue = "false") boolean full) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        log.info("[PO] GET /batches/{}/report format={} full={}", batchNo, format, full);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchNo", batchNo);
        result.put("format", format);

        // 完整 Markdown 报表（Skill 包直接转述 llm 字段）
        StringBuilder md = new StringBuilder();
        md.append("## 采购批次 **").append(batchNo).append("** 执行报表\n\n");
        md.append("- **执行人**：张三（E1024）\n");
        md.append("- **批次创建时间**：").append(MOCK_TODAY).append(" 10:00\n");
        md.append("- **ERP 下单时间**：").append(MOCK_TODAY).append(" 10:15\n\n");

        md.append("### 1. 比价口径\n");
        md.append("- 窗口：近 12 个月\n");
        md.append("- 基础：不含税最低价\n");
        md.append("- 币种基准：同币种\n\n");

        md.append("### 2. 汇总\n");
        md.append("| 申请单 | 物料 | 数量 | 含税合计 | 供应商 | ERP 订单号 |\n");
        md.append("|--------|------|------|----------|--------|-----------|\n");
        md.append("| CGSQ00456 | M001 冷轧钢板 3mm | 100 张 | ¥20,930 | 华东金属 | POK326001 |\n");
        md.append("| CGSQ00457 | M001 冷轧钢板 3mm | 250 张 | ¥52,325 | 华东金属 | POK326001 |\n");
        md.append("| CGSQ00460 | M001 冷轧钢板 3mm |  60 张 | ¥12,558 | 华东金属 | POK326001 |\n");
        md.append("| CGSQ00459 | M003 密封圈      |  80 件 | ¥ 3,616 | 恒信密封 | POK326002 |\n");
        md.append("| CGSQ00458 | M002 轴承 6205   |  50 个 | ¥ 8,625 | 精工轴承 | POK326003 |\n\n");

        md.append("### 3. 拆合单说明\n");
        md.append("- **POK326001**：CGSQ00456/457/460 三单物料相同、供应商相同 → 自动合单\n\n");

        md.append("### 4. 供应商通知\n");
        md.append("- 已触发企微推送（定时 08:00 发送），通知任务已创建，将在 **").append(MOCK_TODAY).append("** 08:00 发送。\n");

        result.put("markdown", md.toString());
        result.put("asOf", MOCK_TODAY);
        result.put("summary", Map.of(
                "reqCount", 5,
                "orderCount", 3,
                "materialCount", 3,
                "netAmount", new BigDecimal("27200"),
                "taxTotal", new BigDecimal("18854")
        ));

        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== 步骤 7 · 全链路追溯 ======================

    /** GET /api/v1/trace — 追溯（erpBillNo / reqBillNo / batchNo 三选一） */
    @GetMapping("/trace")
    public Result<Map<String, Object>> trace(
            @RequestParam(required = false) String erpBillNo,
            @RequestParam(required = false) String reqBillNo,
            @RequestParam(required = false) String batchNo,
            @RequestParam(defaultValue = "false") boolean full) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        log.info("[PO] GET /trace erp={} req={} batch={}", erpBillNo, reqBillNo, batchNo);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("target", Map.of(
                "erpBillNo", erpBillNo == null ? "" : erpBillNo,
                "reqBillNo", reqBillNo == null ? "" : reqBillNo,
                "batchNo", batchNo == null ? "" : batchNo
        ));

        List<Map<String, Object>> timeline = new ArrayList<>();
        timeline.add(traceEvent("REQ_CREATE", "2026-10-10 09:23", "ERP",
                "采购申请单 CGSQ00456 由 张三 提交，物料 M001 冷轧钢板 3mm × 100 张"));
        timeline.add(traceEvent("PO_BATCH_CREATE", MOCK_TODAY + " 10:00", "PO Agent",
                "Skill 批次 " + (batchNo == null ? "PO-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-001" : batchNo) + " 创建，占用申请单"));
        timeline.add(traceEvent("PO_COMPARE", MOCK_TODAY + " 10:03", "PO Agent",
                "比价：M001 候选供应商 3 家，华东金属材料有限公司 不含税 ¥155/张 最低价，自动定商"));
        timeline.add(traceEvent("PO_PLAN", MOCK_TODAY + " 10:06", "PO Agent",
                "生成 3 张采购订单预案（合单：同一供应商自动合并）"));
        timeline.add(traceEvent("PO_SUBMIT", MOCK_TODAY + " 10:15", "PO Agent",
                "用户明确确认后，POK326001/002/003 三张单据写入金蝶 ERP"));
        timeline.add(traceEvent("ERP_SAVE", MOCK_TODAY + " 10:16", "ERP",
                "POK326001/002/003 金蝶保存成功，状态 FStatus=2 已保存"));
        timeline.add(traceEvent("ERP_AUDIT", MOCK_TODAY + " 10:18", "ERP",
                "POK326001/002/003 审核通过"));
        result.put("timeline", timeline);

        Map<String, Object> whyPicked = new LinkedHashMap<>();
        whyPicked.put("materialCode", "M001");
        whyPicked.put("materialName", "冷轧钢板 3mm");
        whyPicked.put("pickedSupplier", "华东金属材料有限公司");
        whyPicked.put("pickedPrice", Map.of("netUnit", 155, "taxInclusive", 175.15, "taxRatePct", 13));
        whyPicked.put("candidates", List.of(
                Map.of("supplier", "华东金属", "netUnit", 155, "comparable", true),
                Map.of("supplier", "精工轴承", "netUnit", 168, "comparable", true),
                Map.of("supplier", "恒信密封", "netUnit", 152, "comparable", false)
        ));
        whyPicked.put("decisionReason", "不含税最低价且同币种同单位可比");
        result.put("whyPicked", whyPicked);

        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== 步骤 8 · 供应商通知 ======================

    /** GET /api/v1/push/tasks — 推送任务列表（预览 / 补推入口） */
    @GetMapping("/push/tasks")
    public Result<Map<String, Object>> pushTasks(
            @RequestParam(required = false) String date,
            @RequestParam(defaultValue = "false") boolean showContent) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        log.info("[PO] GET /push/tasks date={} showContent={}", date, showContent);

        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, Object>> tasks = new ArrayList<>();
        tasks.add(buildPushStub("psh_" + UUID.randomUUID().toString().substring(0, 8),
                MOCK_TODAY, "华东金属材料有限公司", 3, "企微", "PENDING"));
        tasks.add(buildPushStub("psh_" + UUID.randomUUID().toString().substring(0, 8),
                MOCK_TODAY, "恒信密封件厂", 1, "企微", "PENDING"));
        tasks.add(buildPushStub("psh_" + UUID.randomUUID().toString().substring(0, 8),
                MOCK_TODAY, "精工轴承股份有限公司", 1, "企微", "PENDING"));
        result.put("tasks", tasks);
        result.put("total", tasks.size());
        result.put("sendWindow", "08:00");
        result.put("asOf", LocalDateTime.now().toString().replace("T", " ").substring(0, 19));

        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    /** POST /api/v1/push/tasks/regenerate — 补建漏掉的推送任务 */
    @PostMapping("/push/tasks/regenerate")
    public Result<Map<String, Object>> pushRegenerate(@RequestBody(required = false) Map<String, Object> body) {
        PoTraceContext.Request ctx = PoTraceContext.get();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("regeneratedCount", 0);
        result.put("message", "没有漏掉的推送任务");
        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    /** POST /api/v1/push/tasks/{pushId}/retry — 补推单个任务 */
    @PostMapping("/push/tasks/{pushId}/retry")
    public Result<Map<String, Object>> pushRetry(@PathVariable String pushId) {
        PoTraceContext.Request ctx = PoTraceContext.get();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pushId", pushId);
        result.put("status", "SENT");
        result.put("sentAt", LocalDateTime.now().toString().replace("T", " ").substring(0, 19));
        return Result.success(result).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== 辅助 ======================

    /** GET /api/v1/health — 健康检查 */
    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("status", "UP");
        h.put("time", LocalDateTime.now().toString().replace("T", " ").substring(0, 19));
        h.put("poKingdeeEnabled", false);  // application.yml 里已设 po.kingdee.enabled=false
        return Result.success(h);
    }

    // ====================== 工具方法 ======================

    private Map<String, Object> buildCompareStub(String batchNo) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchNo", batchNo);
        result.put("status", "COMPARED");
        result.put("asOf", MOCK_TODAY);

        result.put("dedupe", Map.of(
                "reqCount", 5,
                "lineCount", 5,
                "materialCount", 3,
                "mergedLineCount", 2
        ));

        List<Map<String, Object>> materials = new ArrayList<>();
        materials.add(Map.of("materialCode", "M001", "materialName", "冷轧钢板 3mm", "spec", "3mm",
                "unit", "张", "reqBillNos", List.of("CGSQ00456", "CGSQ00457", "CGSQ00460"),
                "totalQty", 410, "defaultSupplierCodes", List.of("S001")));
        materials.add(Map.of("materialCode", "M002", "materialName", "进口轴承 6205", "spec", "6205",
                "unit", "个", "reqBillNos", List.of("CGSQ00458"),
                "totalQty", 50, "defaultSupplierCodes", List.of("S003")));
        materials.add(Map.of("materialCode", "M003", "materialName", "特种密封圈", "spec", "",
                "unit", "件", "reqBillNos", List.of("CGSQ00459"),
                "totalQty", 80, "defaultSupplierCodes", List.of("S002")));
        result.put("materials", materials);

        // 候选供应商（M001 有 3 家）
        List<Map<String, Object>> candidates = new ArrayList<>();
        candidates.add(Map.of("materialCode", "M001", "supplierCode", "S001", "supplierName", "华东金属材料有限公司",
                "netUnit", 155, "taxInclusive", 175.15, "taxRatePct", 13, "orderCount", 12, "comparable", true,
                "lastOrderAt", "2026-09-15", "source", "HISTORY"));
        candidates.add(Map.of("materialCode", "M001", "supplierCode", "S003", "supplierName", "精工轴承股份有限公司",
                "netUnit", 168, "taxInclusive", 189.84, "taxRatePct", 13, "orderCount", 5, "comparable", true,
                "lastOrderAt", "2026-08-20", "source", "HISTORY"));
        candidates.add(Map.of("materialCode", "M001", "supplierCode", "S002", "supplierName", "恒信密封件厂",
                "netUnit", 152, "taxInclusive", 171.76, "taxRatePct", 13, "orderCount", 2, "comparable", false,
                "reason", "币种不同（本币 vs USD）"));
        result.put("candidates", candidates);

        // 决策
        List<Map<String, Object>> decisions = new ArrayList<>();
        decisions.add(Map.of("materialCode", "M001", "decisionType", "LOWEST",
                "supplierCode", "S001", "supplierName", "华东金属材料有限公司",
                "netUnit", 155, "taxInclusive", 175.15, "needUserInput", false, "warnings", List.of()));
        decisions.add(Map.of("materialCode", "M002", "decisionType", "DEFAULT",
                "supplierCode", "S003", "supplierName", "精工轴承股份有限公司",
                "netUnit", 150, "taxInclusive", 169.50, "needUserInput", false, "warnings", List.of()));
        decisions.add(Map.of("materialCode", "M003", "decisionType", "MANUAL",
                "needUserInput", true, "prompt", "历史仅有 2 笔订单，价格数据不足。请选择供应商代码或确认跳过。",
                "warnings", List.of("PRICE_DATA_INSUFFICIENT")));
        result.put("decisions", decisions);

        // unresolved = M003 需要人工补商
        List<Map<String, Object>> unresolved = new ArrayList<>();
        unresolved.add(Map.of("materialCode", "M003", "materialName", "特种密封圈",
                "prompt", "历史仅有 2 笔订单，价格数据不足。请选择供应商代码或确认跳过。",
                "warnings", List.of("PRICE_DATA_INSUFFICIENT")));
        result.put("unresolved", unresolved);

        result.put("stats", Map.of(
                "materialCount", 3, "autoResolvedCount", 2, "manualCount", 1,
                "unresolvedCount", 1, "candidateCount", 6, "notComparableCount", 1
        ));
        result.put("pricingPolicy", Map.of(
                "window", "P12M", "windowStart", "2025-11-13", "windowEnd", MOCK_TODAY,
                "taxBasis", "NET_LOWEST", "currencyBasis", "SAME_CURRENCY",
                "staleDays", 90, "deviationThresholdPct", 15
        ));
        return result;
    }

    private Map<String, Object> buildStubOrder(String planNo, String supplier, int totalQty,
                                               BigDecimal netAmount, BigDecimal taxTotal,
                                               String earliestDate, String latestDate, String mergeSplitReason) {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("planNo", planNo);
        order.put("supplierCode", "S001");
        order.put("supplierName", supplier);
        order.put("entryCount", 1);
        order.put("totalQty", totalQty);
        order.put("netAmount", netAmount);
        order.put("taxTotal", taxTotal);
        order.put("earliestRequireDate", earliestDate);
        order.put("latestRequireDate", latestDate);
        order.put("mergeSplitReason", mergeSplitReason == null ? "" : mergeSplitReason);
        return order;
    }

    private Map<String, Object> buildPushStub(String pushId, String date, String supplier,
                                               int orderCount, String channel, String status) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("pushId", pushId);
        t.put("date", date);
        t.put("supplier", supplier);
        t.put("orderCount", orderCount);
        t.put("channel", channel);
        t.put("status", status);
        return t;
    }

    private Map<String, Object> traceEvent(String action, String time, String source, String message) {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("action", action);
        ev.put("time", time);
        ev.put("source", source);
        ev.put("message", message);
        return ev;
    }

    private static List<String> toList(Object o) {
        if (o == null) return List.of();
        if (o instanceof List<?> l) {
            List<String> out = new ArrayList<>();
            for (Object x : l) out.add(String.valueOf(x));
            return out;
        }
        return List.of(String.valueOf(o));
    }

    private static int toInt(Object o, int def) {
        if (o == null) return def;
        try { return Integer.parseInt(String.valueOf(o)); } catch (NumberFormatException ignored) { return def; }
    }
}
