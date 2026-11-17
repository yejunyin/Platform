package com.enterprise.brain.task.po.adapter.kingdee;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 金蝶采购下单 adapter 单元测试。
 * <p>对应原 Python 版 20 个用例，全部走 {@link StubErpServer} 模拟 ERP，不依赖真实网络或 Redis。</p>
 */
class KingdeeAdapterTest {

    private static final String BASE = "http://erp.test/K3Cloud";
    private static final String LOGIN_URL = BASE
            + "/Kingdee.BOS.WebApi.ServicesStub.AuthService.LoginBySign.common.kdsvc";
    private static final String QUERY_URL = BASE
            + "/Kingdee.BOS.WebApi.ServicesStub.DynamicFormService.ExecuteBillQuery.common.kdsvc";
    private static final String SAVE_URL = BASE
            + "/Kingdee.BOS.WebApi.ServicesStub.DynamicFormService.Save.common.kdsvc";

    private static final String LOGIN_OK = "{\"FormId\":\"LoginResponse\"}";

    private PoKingdeeProperties props;
    private StubErpServer erp;
    private KingdeeSessionManager sessionManager;
    private KingdeeBillClient client;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        props = new PoKingdeeProperties();
        props.setEnabled(true);
        props.setBaseUrl(BASE);
        props.setAcctId("100001");
        props.setUsername("AGENT_INTEGRATION");
        props.setAppId("test-app-id");
        props.setAppSecret("supersecret123");
        props.setLcid(2052);
        props.setSessionMaxLifetimeSeconds(3600L);
        props.setSessionExpireMarginSeconds(300L);
        props.setUseRedisCache(false);

        erp = new StubErpServer();
        RestTemplate restTemplate = new RestTemplate(erp);
        sessionManager = new KingdeeSessionManager(props, restTemplate, objectMapper, null);
        client = new KingdeeBillClient(sessionManager, props, restTemplate, objectMapper);
    }

    // ==================================================================
    // 1. 登录成功
    // ==================================================================

    @Test
    @DisplayName("登录成功：返回 SessionState，Cookie 正确解析")
    void loginReturnsSessionState() {
        erp.setHandler((url, body, headers) -> StubErpServer.StubResponse.ok(
                LOGIN_OK, "kdservice-sessionid=abc123; Path=/; HttpOnly"));

        SessionState session = sessionManager.getSession();

        assertThat(session.getCookies()).containsEntry("kdservice-sessionid", "abc123");
        assertThat(session.isExpired()).isFalse();
        assertThat(session.isExpiringSoon(300)).isFalse();
        assertThat(session.toCookieHeader()).isEqualTo("kdservice-sessionid=abc123");
    }

    @Test
    @DisplayName("缓存命中：第二次 getSession 不再发起 HTTP 登录")
    void cacheHitSkipsHttp() {
        erp.setHandler((url, body, headers) -> StubErpServer.StubResponse.ok(
                LOGIN_OK, "kdservice-sessionid=abc"));

        sessionManager.getSession();
        sessionManager.getSession();

        assertThat(erp.count("LoginBySign")).isEqualTo(1);
    }

    @Test
    @DisplayName("LoginBySign 请求体格式：parameters=[acctId, username, appId, timestamp, sign, lcid]，appSecret 不出现")
    void loginPayloadFormat() {
        erp.setHandler((url, body, headers) -> StubErpServer.StubResponse.ok(
                LOGIN_OK, "kdservice-sessionid=abc"));

        sessionManager.getSession();

        String body = erp.lastBodyContaining("LoginBySign");
        // 必须用 parameters 做 key（金蝶官方规范，旧版错误地用了 data）
        assertThat(body).contains("\"parameters\"");
        // 必须包含 acctId / username / appId / lcid
        assertThat(body).contains("\"100001\"")
                .contains("\"AGENT_INTEGRATION\"")
                .contains("\"test-app-id\"")
                .contains("2052");
        // sign 是 SHA256 hex，64 位小写
        assertThat(body).matches("(?s).*\"[0-9a-f]{64}\".*");
        // ⚠️ 关键安全断言：appSecret 绝不进入网络层
        assertThat(body).doesNotContain("supersecret123");
    }

    // ==================================================================
    // 2. 登录失败
    // ==================================================================

    @Test
    @DisplayName("AppSecret 错误：抛 LoginFailed 且带金蝶错误信息")
    void appSecretWrongRaisesLoginFailed() {
        erp.setHandler((url, body, headers) -> StubErpServer.StubResponse.ok(
                "{\"FormId\":\"KDSServiceError\",\"Message\":\"登录失败：应用密钥无效\"}"));

        assertThatThrownBy(() -> sessionManager.getSession())
                .isInstanceOf(KingdeeException.LoginFailed.class)
                .hasMessageContaining("应用密钥无效");
    }

    @Test
    @DisplayName("登录 HTTP 500 且响应非 JSON：抛 LoginFailed")
    void loginHttp500RaisesLoginFailed() {
        erp.setHandler((url, body, headers) -> new StubErpServer.StubResponse(500, "ERP crashed", List.of()));

        assertThatThrownBy(() -> sessionManager.getSession())
                .isInstanceOf(KingdeeException.LoginFailed.class);
    }

    @Test
    @DisplayName("登录时 IO 异常：抛 NetworkError")
    void loginIoErrorRaisesNetworkError() {
        erp.setHandler((url, body, headers) -> {
            throw new IOException("connect timed out");
        });

        assertThatThrownBy(() -> sessionManager.getSession())
                .isInstanceOf(KingdeeException.NetworkError.class);
    }

    @Test
    @DisplayName("登录失败不写缓存：下次 getSession 重新发起登录")
    void loginFailureNotCached() {
        erp.setHandler((url, body, headers) -> new StubErpServer.StubResponse(500, "boom", List.of()));
        assertThatThrownBy(() -> sessionManager.getSession()).isInstanceOf(KingdeeException.LoginFailed.class);

        erp.setHandler((url, body, headers) -> StubErpServer.StubResponse.ok(
                LOGIN_OK, "kdservice-sessionid=ok"));
        SessionState session = sessionManager.getSession();

        assertThat(session.getCookies()).containsEntry("kdservice-sessionid", "ok");
        assertThat(erp.count("LoginBySign")).isEqualTo(2);
    }

    @Test
    @DisplayName("invalidate 后：下次 getSession 重新登录")
    void invalidateTriggersRelogin() {
        erp.setHandler((url, body, headers) -> StubErpServer.StubResponse.ok(
                LOGIN_OK, "kdservice-sessionid=abc"));

        sessionManager.getSession();
        assertThat(erp.count("LoginBySign")).isEqualTo(1);

        sessionManager.invalidate();
        sessionManager.getSession();

        assertThat(erp.count("LoginBySign")).isEqualTo(2);
    }

    // ==================================================================
    // 3. 会话失效自动重登
    // ==================================================================

    @Test
    @DisplayName("客户端遇到会话失效：清缓存 → 重登 → 重试一次成功")
    void clientRetriesOnSessionExpired() throws Exception {
        AtomicInteger loginCount = new AtomicInteger();
        AtomicInteger queryCount = new AtomicInteger();

        erp.setHandler((url, body, headers) -> {
            if (url.contains("LoginBySign")) {
                int n = loginCount.incrementAndGet();
                return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=session" + n);
            }
            if (url.contains("ExecuteBillQuery")) {
                if (queryCount.incrementAndGet() == 1) {
                    return StubErpServer.StubResponse.ok(
                            "{\"FormId\":\"KDSServiceError\",\"Message\":\"登录会话已失效\"}");
                }
                return StubErpServer.StubResponse.ok(
                        "{\"FormId\":\"ExecuteBillQuery\",\"Rows\":[[\"PO001\",\"2026-11-01\"]],\"TotalCount\":1}");
            }
            return StubErpServer.StubResponse.ok("{}");
        });

        JsonNode result = client.executeBillQuery(
                "PUR_PurchaseOrder", "FBillNo,FDate", "FDocumentStatus = C", "", 2000, false);

        assertThat(result.path("TotalCount").asInt()).isEqualTo(1);
        assertThat(loginCount.get()).isEqualTo(2);   // 首次登录 + 失效后重登
        assertThat(queryCount.get()).isEqualTo(2);   // 首次 + 重试
    }

    // ==================================================================
    // 4. 并发单飞锁
    // ==================================================================

    @Test
    @DisplayName("10 线程并发 getSession：只触发 1 次 HTTP 登录")
    void concurrentGetSessionTriggersOneLogin() throws Exception {
        AtomicInteger loginCount = new AtomicInteger();
        erp.setHandler((url, body, headers) -> {
            int n = loginCount.incrementAndGet();
            try {
                Thread.sleep(50);  // 放大并发窗口
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=s" + n);
        });

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicReference<Throwable> error = new AtomicReference<>();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    sessionManager.getSession();
                } catch (Throwable t) {
                    error.compareAndSet(null, t);
                } finally {
                    done.countDown();
                }
            });
        }

        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(error.get()).isNull();
        assertThat(loginCount.get()).isEqualTo(1);
        assertThat(erp.count("LoginBySign")).isEqualTo(1);
    }

    // ==================================================================
    // 5. FilterString 注入防护
    // ==================================================================

    @Test
    @DisplayName("FilterString 含单引号：拒绝")
    void rejectSingleQuote() {
        assertThatThrownBy(() -> client.executeBillQuery(
                "PUR_PurchaseOrder", "FBillNo", "FBillNo = 'PO001' OR 1=1 --", "", 2000, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("单引号");
    }

    @Test
    @DisplayName("FilterString 含非法字符（分号）：拒绝")
    void rejectSemicolon() {
        assertThatThrownBy(() -> client.executeBillQuery(
                "PUR_PurchaseOrder", "FBillNo", "FBillNo = PO001; DROP TABLE X", "", 2000, false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("FilterString 正常表达式：通过")
    void allowNormalFilter() {
        erp.setHandler((url, body, headers) -> {
            if (url.contains("LoginBySign")) {
                return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=abc");
            }
            return StubErpServer.StubResponse.ok(
                    "{\"FormId\":\"ExecuteBillQuery\",\"Rows\":[],\"TotalCount\":0}");
        });

        assertThat(client.executeBillQuery(
                "PUR_PurchaseOrder", "FBillNo", "FDocumentStatus = C AND FDate >= 2026-01-01", "", 2000, false))
                .isNotNull();
    }

    @Test
    @DisplayName("FilterString 为空：通过")
    void allowEmptyFilter() {
        erp.setHandler((url, body, headers) -> {
            if (url.contains("LoginBySign")) {
                return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=abc");
            }
            return StubErpServer.StubResponse.ok(
                    "{\"FormId\":\"ExecuteBillQuery\",\"Rows\":[],\"TotalCount\":0}");
        });

        assertThat(client.executeBillQuery(
                "PUR_PurchaseOrder", "FBillNo", "", "", 2000, false)).isNotNull();
    }

    // ==================================================================
    // 6. ExecuteBillQuery 自动分页
    // ==================================================================

    @Test
    @DisplayName("ExecuteBillQuery 自动分页：4500 行翻 3 页")
    void autoPagination() {
        int total = 4500;
        int pageSize = 2000;
        AtomicInteger queryCount = new AtomicInteger();

        erp.setHandler((url, body, headers) -> {
            if (url.contains("LoginBySign")) {
                return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=page");
            }
            queryCount.incrementAndGet();
            JsonNode req = readJson(body);
            int startRow = req.path("parameters").path(0).path("StartRow").asInt(0);
            int limit = req.path("parameters").path(0).path("Limit").asInt(pageSize);

            int rowsInPage = Math.max(0, Math.min(limit, total - startRow));
            StringBuilder rows = new StringBuilder("[");
            for (int i = 0; i < rowsInPage; i++) {
                if (i > 0) rows.append(',');
                rows.append("[\"PO").append(startRow + i).append("\",\"2026-11-01\"]");
            }
            rows.append(']');

            return StubErpServer.StubResponse.ok(
                    "{\"FormId\":\"ExecuteBillQuery\",\"Rows\":" + rows + ",\"TotalCount\":" + total + "}");
        });

        JsonNode result = client.executeBillQuery(
                "PUR_PurchaseOrder", "FBillNo,FDate", "FDocumentStatus = C", "", pageSize, true);

        assertThat(result.path("TotalCount").asInt()).isEqualTo(total);
        assertThat(result.path("Rows").size()).isEqualTo(total);
        assertThat(queryCount.get()).isEqualTo(3);  // 2000 + 2000 + 500
    }

    // ==================================================================
    // 7. Save 写操作错误分类
    // ==================================================================

    @Test
    @DisplayName("Save 字段不存在：抛 ValidationFailed")
    void saveValidationError() {
        erp.setHandler((url, body, headers) -> {
            if (url.contains("LoginBySign")) {
                return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=ok");
            }
            return StubErpServer.StubResponse.ok(
                    "{\"FormId\":\"KDSServiceError\",\"Message\":\"字段 FSupplierId 不存在或无效\"}");
        });

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("FBillNo", "");
        model.put("FPOOrderEntry", List.of());

        assertThatThrownBy(() -> client.save("PUR_PurchaseOrder", model, null))
                .isInstanceOf(KingdeeException.ValidationFailed.class);
    }

    @Test
    @DisplayName("Save 通用失败：抛 SaveFailed")
    void saveGenericFailure() {
        erp.setHandler((url, body, headers) -> {
            if (url.contains("LoginBySign")) {
                return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=ok");
            }
            return StubErpServer.StubResponse.ok(
                    "{\"FormId\":\"KDSServiceError\",\"Message\":\"保存失败，请检查单据数据\"}");
        });

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("FBillNo", "");

        assertThatThrownBy(() -> client.save("PUR_PurchaseOrder", model, null))
                .isInstanceOf(KingdeeException.SaveFailed.class);
    }

    @Test
    @DisplayName("写操作超时：抛 Timeout(write=true)，绝不自动重试")
    void writeTimeoutNeverRetries() {
        erp.setHandler((url, body, headers) -> {
            if (url.contains("LoginBySign")) {
                return StubErpServer.StubResponse.ok(LOGIN_OK, "kdservice-sessionid=ok");
            }
            throw new IOException("read timed out");
        });

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("FBillNo", "");

        assertThatThrownBy(() -> client.save("PUR_PurchaseOrder", model, null))
                .isInstanceOf(KingdeeException.Timeout.class)
                .satisfies(e -> assertThat(((KingdeeException.Timeout) e).isWrite()).isTrue());

        // 写操作只发一次，不重试
        assertThat(erp.count("DynamicFormService.Save")).isEqualTo(1);
    }

    // ==================================================================
    // 8. 会话过期判定
    // ==================================================================

    @Test
    @DisplayName("会话健康：不标记为需刷新")
    void healthySessionNotExpiring() {
        SessionState state = new SessionState(
                new LinkedHashMap<>(Map.of("kdservice-sessionid", "abc")),
                LocalDateTime.now(),
                LocalDateTime.now().plusHours(1));

        assertThat(state.isExpiringSoon(300)).isFalse();
        assertThat(state.isExpired()).isFalse();
    }

    @Test
    @DisplayName("会话剩余 5 分钟：标记为需刷新")
    void sessionExpiringSoon() {
        SessionState state = new SessionState(
                new LinkedHashMap<>(Map.of("kdservice-sessionid", "abc")),
                LocalDateTime.now().minusMinutes(55),
                LocalDateTime.now().plusMinutes(5));

        assertThat(state.isExpiringSoon(300)).isTrue();
    }

    @Test
    @DisplayName("会话已过期：标记为需刷新")
    void sessionAlreadyExpired() {
        SessionState state = new SessionState(
                new LinkedHashMap<>(Map.of("kdservice-sessionid", "abc")),
                LocalDateTime.now().minusHours(2),
                LocalDateTime.now().minusHours(1));

        assertThat(state.isExpiringSoon(300)).isTrue();
        assertThat(state.isExpired()).isTrue();
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private JsonNode readJson(String text) {
        try {
            return objectMapper.readTree(text);
        } catch (Exception e) {
            throw new IllegalStateException("测试数据不是合法 JSON: " + text, e);
        }
    }
}
