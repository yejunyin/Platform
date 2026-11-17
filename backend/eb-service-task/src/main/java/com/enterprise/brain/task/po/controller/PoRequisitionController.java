package com.enterprise.brain.task.po.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.po.support.PoTraceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 采购下单 PO 模块 —— 面向 Skill 包的 REST 接口。
 * <p>路径前缀 /api/v1，跟 Skill 包 client.py 的固定拼接对齐。</p>
 *
 * <p>当前阶段：Controller 先返回 stub 数据，跳过真实金蝶调用。
 * 目的是先打通 Skill 包 → Java Service 的完整闭环，验证：
 * <ul>
 *   <li>Skill 包 HTTP 请求发出、Headers 正确（X-Trace-Id / X-Tenant-Id / Authorization）</li>
 *   <li>PoContextInterceptor 能透传 Headers 进 ThreadLocal</li>
 *   <li>ControllerAdvice 能把异常映射成 Skill 包期望的 error 信封</li>
 *   <li>成功响应 Skill 包能正确解析 data 字段并渲染</li>
 * </ul>
 * 闭环通了之后，再把 stub 实现换成真实的 KingdeeBillClient.ExecuteBillQuery。</p>
 */
@RestController
@RequestMapping("/api/v1")
@Slf4j
public class PoRequisitionController {

    /**
     * GET /api/v1/requisitions
     * <p>查询当前登录人名下待处理的采购申请单。</p>
     * <p>query 参数对齐 Skill 包 call("GET", "/requisitions", query={...}) 的拼接：
     * days, reqNo, limit, includeClaimed。</p>
     */
    @GetMapping("/requisitions")
    public Result<Map<String, Object>> listRequisitions(
            @RequestParam(defaultValue = "30") int days,
            @RequestParam(defaultValue = "") String reqNo,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "false") boolean includeClaimed) {

        PoTraceContext.Request ctx = PoTraceContext.get();
        log.info("[PO] GET /requisitions traceId={} gucUserId={} days={} reqNo={}",
                ctx == null ? "-" : ctx.traceId(),
                ctx == null ? "-" : ctx.gucUserId(), days, reqNo);

        // TODO 替换：调 KingdeeBillClient.ExecuteBillQuery("PUR_Requisition", ...) 真正查金蝶
        Map<String, Object> data = buildStubRequisitions(ctx, days, reqNo, limit, includeClaimed);
        return Result.success(data).traceId(ctx == null ? "" : ctx.traceId());
    }

    // ====================== stub 数据 ======================

    /**
     * 跟 mock_backend.py 里模拟的申请单完全一致，便于对比 real/mock 模式。
     */
    private Map<String, Object> buildStubRequisitions(
            PoTraceContext.Request ctx, int days, String reqNo, int limit, boolean includeClaimed) {

        String nowIso = LocalDate.now().toString();

        List<Map<String, Object>> all = List.of(
                stubReq("CGSQ00456", "M001", "冷轧钢板 3mm", 100, "张",
                        "2026-10-25", "华丽一厂采购部", "华东金属材料有限公司", null),
                stubReq("CGSQ00457", "M001", "冷轧钢板 3mm", 250, "张",
                        "2026-10-28", "华丽一厂采购部", "华东金属材料有限公司", null),
                stubReq("CGSQ00459", "M003", "特种密封圈", 80, "件",
                        "2026-10-30", "华丽一厂采购部", "恒信密封件厂", null),
                stubReq("CGSQ00458", "M002", "进口轴承 6205", 50, "个",
                        "2026-11-02", "华丽一厂采购部", "精工轴承股份有限公司", null),
                stubReq("CGSQ00460", "M001", "冷轧钢板 3mm", 60, "张",
                        "2026-12-20", "华丽二厂采购部", "华东金属材料有限公司", null)
        );

        List<Map<String, Object>> items = new ArrayList<>(all);
        if (reqNo != null && !reqNo.isBlank()) {
            items.removeIf(r -> !reqNo.equals(r.get("reqBillNo")));
        }
        if (items.size() > limit) {
            items = new ArrayList<>(items.subList(0, limit));
        }

        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("gucUserName", "张三");
        identity.put("erpUserNo", "E1024");

        List<String> orgNames = List.of("华丽一厂采购部", "华丽二厂采购部");
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("purchaseOrgNames", orgNames);
        scope.put("purchaseOrgIds", List.of("ORG-001", "ORG-002"));
        scope.put("days", days);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("count", items.size());
        result.put("identity", identity);
        result.put("scope", scope);
        result.put("asOf", nowIso);

        Map<String, Integer> excluded = new LinkedHashMap<>();
        excluded.put("CLOSED", 1);
        excluded.put("NOT_OWNER", 1);
        result.put("excluded", excluded);

        return result;
    }

    private static Map<String, Object> stubReq(
            String reqBillNo, String materialCode, String materialName, int qty, String unit,
            String requireDate, String purchaseOrgName, String defaultSupplierName,
            String claimStatus) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("materialCode", materialCode);
        line.put("materialName", materialName);
        line.put("qty", qty);
        line.put("unit", unit);
        line.put("requireDate", requireDate);
        line.put("defaultSupplierCode", "");
        line.put("defaultSupplierName", defaultSupplierName);

        Map<String, Object> req = new LinkedHashMap<>();
        req.put("reqBillNo", reqBillNo);
        req.put("purchaseOrgName", purchaseOrgName);
        req.put("claimStatus", claimStatus == null ? "AVAILABLE" : claimStatus);
        req.put("lines", List.of(line));
        return req;
    }
}
