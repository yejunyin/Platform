package com.enterprise.brain.task.po.adapter.kingdee;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 金蝶云星空 WebAPI 通用调用客户端（采购下单专用）。
 * <p>职责：</p>
 * <ul>
 *   <li>带会话的 POST 调用：自动取 Cookie → 发送 → 会话失效重试 1 次</li>
 *   <li>ExecuteBillQuery 自动分页（金蝶 Limit 上限 2000）</li>
 *   <li>FilterString 注入防护：单引号拒绝（星空转义规则各版本不一致，直接白名单）</li>
 *   <li>错误分类：KDSServiceError 字段不存在 → ValidationFailed；Save 失败 → SaveFailed；会话失效 → SessionExpired</li>
 *   <li>写操作超时 → 抛 Timeout(write=true)，**绝不自动重试**（结果未知 = 可能已建单）</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "po.kingdee.enabled", havingValue = "true")
public class KingdeeBillClient {

    private static final String BILL_QUERY_PATH =
            "/Kingdee.BOS.WebApi.ServicesStub.DynamicFormService.ExecuteBillQuery.common.kdsvc";
    private static final String VIEW_PATH =
            "/Kingdee.BOS.WebApi.ServicesStub.DynamicFormService.View.common.kdsvc";
    private static final String SAVE_PATH =
            "/Kingdee.BOS.WebApi.ServicesStub.DynamicFormService.Save.common.kdsvc";
    private static final String SUBMIT_PATH =
            "/Kingdee.BOS.WebApi.ServicesStub.DynamicFormService.Submit.common.kdsvc";
    private static final String AUDIT_PATH =
            "/Kingdee.BOS.WebApi.ServicesStub.DynamicFormService.Audit.common.kdsvc";

    /** 星空 ExecuteBillQuery Limit 上限 */
    private static final int MAX_QUERY_LIMIT = 2000;

    /** 会话失效错误信息里可能出现的关键字（金蝶各版本措辞不同） */
    private static final Set<String> SESSION_EXPIRED_MARKERS = Set.of(
            "session", "登录", "login", "timeout", "过期", "失效", "cookie"
    );

    /** FilterString 注入防护：白名单字符（不含单引号） */
    private static final Pattern FILTER_ALLOWED =
            Pattern.compile("^[A-Za-z0-9_\\- ,.*>=<()%\\[\\]\\x1e]+$");

    private final KingdeeSessionManager sessionManager;
    private final PoKingdeeProperties props;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    public KingdeeBillClient(KingdeeSessionManager sessionManager,
                             PoKingdeeProperties props,
                             @Qualifier("poKingdeeRestTemplate") RestTemplate restTemplate,
                             ObjectMapper objectMapper) {
        this.sessionManager = sessionManager;
        this.props = props;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    // ==================================================================
    // 通用入口
    // ==================================================================

    /**
     * 通用 POST 调用（跟现有 KingdeeService.baseRequestBody + parameters 格式对齐）。
     * 自动处理会话失效重试 1 次、超时区分读写。
     *
     * @param method  服务方法名：ExecuteBillQuery / View / Save / Submit / Audit
     * @param path    完整服务端点（含 DynamicFormService.{method}.common.kdsvc）
     * @param body    body 的 parameters 列表元素（各方法格式不同）
     * @param isWrite true=写操作（Save/Submit/Audit），false=读操作（Query/View）
     */
    public JsonNode call(String method, String path, Object body, boolean isWrite) {
        String url = props.getBaseUrl() + path;
        Map<String, Object> fullBody = baseRequestBody();
        fullBody.put("parameters", Collections.singletonList(body));

        int attempts = 0;
        int maxAttempts = 2;  // 首次 + 会话失效后重试 1 次
        while (attempts < maxAttempts) {
            attempts++;
            SessionState session = sessionManager.getSession();

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set(HttpHeaders.COOKIE, session.toCookieHeader());

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(fullBody, headers);

            long t0 = System.currentTimeMillis();
            String responseBody;
            int status;

            try {
                ResponseEntity<String> resp = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
                responseBody = resp.getBody();
                status = resp.getStatusCode().value();
            } catch (ResourceAccessException e) {
                // RestTemplate 的 timeout 也走这里
                long elapsed = System.currentTimeMillis() - t0;
                if (isWrite) {
                    throw new KingdeeException.Timeout(
                            "写操作超时 (" + elapsed + "ms), method=" + method
                                    + " — 结果未知，绝对不要自动重试", true);
                }
                if (attempts >= maxAttempts) {
                    throw new KingdeeException.NetworkError("请求超时: " + e.getMessage(), e);
                }
                log.warn("[PO-Kingdee] {} 超时, 重试第 {} 次 ...", method, attempts + 1);
                continue;
            } catch (RestClientException e) {
                throw new KingdeeException.NetworkError("ERP 调用异常: " + e.getMessage(), e);
            }

            long elapsed = System.currentTimeMillis() - t0;
            JsonNode root;
            try {
                root = objectMapper.readTree(responseBody);
            } catch (Exception e) {
                throw new KingdeeException(
                        "UPSTREAM_BAD_RESPONSE",
                        "ERP 返回非 JSON (HTTP " + status + "), body=" + truncate(responseBody, 200));
            }

            // 会话失效 → invalidate + 重登 + 重试（仅此一次）
            if (status == 200 && isSessionExpired(root)) {
                if (attempts >= maxAttempts) {
                    throw new KingdeeException.SessionExpired(
                            "会话已失效且重登后仍失败, method=" + method);
                }
                log.warn("[PO-Kingdee] {} 会话失效, 清缓存重登, 重试第 {} 次 ...", method, attempts + 1);
                sessionManager.invalidate();
                continue;
            }

            // HTTP 非 2xx
            if (status >= 400) {
                throw classifyHttpError(status, root, method, isWrite);
            }

            // 业务层 KDSServiceError（但不是会话失效）
            if ("KDSServiceError".equals(root.path("FormId").asText())) {
                throw classifyKingdeeError(root, method, isWrite);
            }

            log.debug("[PO-Kingdee] {} OK, status={}, elapsed={}ms", method, status, elapsed);
            return root;
        }
        throw new KingdeeException.SessionExpired("会话失效多次，已放弃重试");
    }

    // ==================================================================
    // 常用方法快捷入口
    // ==================================================================

    /**
     * ExecuteBillQuery —— 自动分页。
     * <p>Limit 上限 2000，超出自动翻页直到读完所有行，返回合并后的 Rows + TotalCount。</p>
     */
    public JsonNode executeBillQuery(String formId, String fieldKeys, String filterString,
                                      String orderString, int limit, boolean autoPaginate) {
        validateFilterString(filterString);

        if (limit > MAX_QUERY_LIMIT) {
            throw new IllegalArgumentException("Limit 上限 " + MAX_QUERY_LIMIT + ", 实际 " + limit);
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("FormId", formId);
        params.put("FieldKeys", fieldKeys);
        params.put("FilterString", filterString);
        params.put("OrderString", orderString == null ? "" : orderString);
        params.put("TopRowCount", 0);
        params.put("StartRow", 0);
        params.put("Limit", limit);

        JsonNode firstPage = call("ExecuteBillQuery", BILL_QUERY_PATH, params, false);

        if (!autoPaginate) {
            return firstPage;
        }

        // 自动翻页
        int total = firstPage.path("TotalCount").asInt(0);
        List<JsonNode> allRows = new ArrayList<>();
        firstPage.path("Rows").forEach(allRows::add);
        int startRow = limit;

        while (startRow < total) {
            Map<String, Object> pageParams = new LinkedHashMap<>(params);
            pageParams.put("StartRow", startRow);
            pageParams.put("Limit", limit);
            JsonNode page = call("ExecuteBillQuery", BILL_QUERY_PATH, pageParams, false);
            JsonNode pageRows = page.path("Rows");
            if (!pageRows.isArray() || pageRows.size() == 0) break;
            pageRows.forEach(allRows::add);
            startRow += limit;
            log.info("[PO-Kingdee] ExecuteBillQuery({}) 翻页: startRow={}, rows={}, total={}",
                    formId, startRow, pageRows.size(), total);
        }

        // 把全量数据按星空格式返回
        try {
            ((com.fasterxml.jackson.databind.node.ObjectNode) firstPage)
                    .putArray("Rows").addAll(allRows);
            ((com.fasterxml.jackson.databind.node.ObjectNode) firstPage)
                    .put("TotalCount", allRows.size());
        } catch (Exception ignored) {
            // 极端情况下 ObjectNode 可能不是可变的，忽略
        }
        return firstPage;
    }

    /**
     * View 查看单据详情。
     * <p>View 的 parameters 是 [formId, {Number: billNo}] 两个元素，
     * 跟 ExecuteBillQuery 的单元素格式不同，所以单独实现。</p>
     */
    public JsonNode view(String formId, String billNo) {
        return viewRaw(formId, billNo);
    }

    /** Save —— 写操作，超时绝对不自动重试 */
    public JsonNode save(String formId, Map<String, Object> model, String needReturnFields) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("FormId", formId);
        body.put("Model", model);
        body.put("CreateOrgId", 0);
        body.put("IsDeleteEntry", "true");
        body.put("ValidateFlag", "true");
        body.put("SubSystemId", "");
        body.put("Number", "");
        body.put("NeedUpDateFields", Collections.emptyList());
        body.put("NeedReturnFields", needReturnFields == null ? List.of("FBillNo", "FID")
                : List.of(needReturnFields.split(",")));
        return call("Save", SAVE_PATH, body, true);
    }

    /** Submit 提交单据 */
    public JsonNode submit(String formId, String pkValue) {
        Map<String, Object> body = Map.of("FormId", formId, "IDs", pkValue);
        return call("Submit", SUBMIT_PATH, body, true);
    }

    /** Audit 审核单据 */
    public JsonNode audit(String formId, String pkValue) {
        Map<String, Object> body = Map.of("FormId", formId, "IDs", pkValue);
        return call("Audit", AUDIT_PATH, body, true);
    }

    // ==================================================================
    // View 特殊 —— parameters 是 [formId, {Number}] 两个元素
    // ==================================================================

    private JsonNode viewRaw(String formId, String billNo) {
        String url = props.getBaseUrl() + VIEW_PATH;
        Map<String, Object> body = baseRequestBody();
        body.put("parameters", List.of(formId, Map.of("Number", billNo)));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HttpHeaders.COOKIE, sessionManager.getSession().toCookieHeader());
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<String> resp = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
            JsonNode root = objectMapper.readTree(resp.getBody());
            if ("KDSServiceError".equals(root.path("FormId").asText())) {
                throw classifyKingdeeError(root, "View", false);
            }
            return root;
        } catch (RestClientException e) {
            throw new KingdeeException.NetworkError("View 调用异常: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new KingdeeException("VIEW_ERROR", "View 调用失败: " + e.getMessage());
        }
    }

    // ==================================================================
    // 内部辅助
    // ==================================================================

    /** 跟现有 KingdeeService.baseRequestBody() 对齐的公共字段 */
    private static Map<String, Object> baseRequestBody() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", "1");
        m.put("useragent", "ApiClient");
        m.put("rid", UUID.randomUUID().toString().replace("-", ""));
        m.put("v", "1.0");
        return m;
    }

    /** 判断响应体是否表示「会话失效」 */
    private static boolean isSessionExpired(JsonNode root) {
        if (!"KDSServiceError".equals(root.path("FormId").asText())) return false;
        String msg = root.path("Message").asText(root.path("Errors").toString()).toLowerCase();
        for (String marker : SESSION_EXPIRED_MARKERS) {
            if (msg.contains(marker)) return true;
        }
        return false;
    }

    private static KingdeeException classifyHttpError(int status, JsonNode root, String method, boolean isWrite) {
        String msg = root.path("Message").asText(
                root.path("Errors").asText("HTTP " + status));
        if (status == 401 || status == 403) {
            return new KingdeeException.SessionExpired("HTTP " + status + " 鉴权失败: " + msg);
        }
        if (isWrite) {
            return new KingdeeException.SaveFailed("HTTP " + status + " 写操作失败: " + msg);
        }
        return new KingdeeException.NetworkError("HTTP " + status + ": " + msg, null);
    }

    private static KingdeeException classifyKingdeeError(JsonNode root, String method, boolean isWrite) {
        String msg = root.path("Message").asText(root.path("Errors").asText());
        // 字段不存在 / 主数据问题 → 校验类
        if (msg.contains("字段不存在") || msg.contains("不存在") || msg.contains("无效") || msg.contains("未设置")) {
            return new KingdeeException.ValidationFailed("校验失败: " + msg);
        }
        if (isWrite) {
            return new KingdeeException.SaveFailed("保存失败: " + msg);
        }
        return new KingdeeException("UPSTREAM_BAD_RESPONSE", "ERP 业务异常: " + msg);
    }

    private static void validateFilterString(String filterString) {
        if (filterString == null || filterString.isBlank()) return;
        // 单引号一律拒绝（星空转义规则各版本不一致）
        if (filterString.contains("'")) {
            throw new IllegalArgumentException(
                    "FilterString 不允许包含单引号 —— 请先做白名单校验或用参数化查询, "
                            + "filterString=" + truncate(filterString, 80));
        }
        if (!FILTER_ALLOWED.matcher(filterString).matches()) {
            throw new IllegalArgumentException(
                    "FilterString 包含非法字符: " + truncate(filterString, 80));
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }
}
