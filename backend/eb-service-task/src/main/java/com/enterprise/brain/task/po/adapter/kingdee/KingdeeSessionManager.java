package com.enterprise.brain.task.po.adapter.kingdee;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 金蝶 LoginBySign 签名会话管理器 —— 单例 Bean。
 * <p>职责：</p>
 * <ul>
 *   <li>LoginBySign 签名登录拿 Cookie（官方推荐方式，替代 LoginByAppSecret/ValidateUser）</li>
 *   <li>双层缓存：进程内（volatile）+ Redis 共享（可选，多 Pod 部署）</li>
 *   <li>单飞锁（ReentrantLock + double-check）—— 并发请求只有一个触发登录</li>
 *   <li>提前轮换：距过期 margin 秒自动换新，不等真过期</li>
 *   <li>{@link #invalidate()} 清缓存，下次 getSession() 重登</li>
 * </ul>
 *
 * <p>签名规则（金蝶官方 LoginBySign）：将 [acctId, username, appId, appSecret, timestamp]
 * 五个字符串排序后拼接，SHA-256 哈希，hex 小写。timestamp 为当前秒数。</p>
 *
 * <p>设计依据：</p>
 * <ul>
 *   <li>金蝶官方文档「WebAPI 登录接口介绍 § LoginBySign」</li>
 *   <li>采购下单智能体设计.md §7.2（密钥铁律 —— AppSecret 只从配置注入，绝不硬编码）</li>
 *   <li>采购下单智能体设计.md §10.1（四道幂等闸 —— 会话管理是第一道）</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "po.kingdee.enabled", havingValue = "true")
public class KingdeeSessionManager {

    private static final String LOGIN_PATH =
            "/Kingdee.BOS.WebApi.ServicesStub.AuthService.LoginBySign.common.kdsvc";

    /** Redis 共享层 key，多 Pod 部署时所有实例共用 */
    private static final String REDIS_KEY = "poa:kingdee:session";

    private final PoKingdeeProperties props;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final RedisTemplate<String, SessionState> redisTemplate;  // null=纯进程内

    /** 进程内会话缓存（单 Pod 场景 99% 命中） */
    private volatile SessionState cachedSession;

    /** 单飞锁 —— 并发请求只有一个线程去调 ERP 登录 */
    private final ReentrantLock loginLock = new ReentrantLock();

    public KingdeeSessionManager(PoKingdeeProperties props,
                                 @Qualifier("poKingdeeRestTemplate") RestTemplate restTemplate,
                                 ObjectMapper objectMapper,
                                 @Nullable RedisTemplate<String, SessionState> redisTemplate) {
        this.props = props;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
    }

    @PostConstruct
    public void init() {
        props.validate();
        if (!props.isEnabled()) {
            log.info("[PO-Kingdee] 采购下单 adapter 未启用（po.kingdee.enabled=false）");
            return;
        }
        log.info("[PO-Kingdee] SessionManager 初始化完成, baseUrl={}, acctId={}, username={}, useRedis={}",
                props.getBaseUrl(), props.getAcctId(), props.getUsername(), props.isUseRedisCache());
    }

    // ==================================================================
    // 对外入口
    // ==================================================================

    /**
     * 拿一个可用会话。自动处理过期、提前轮换、并发登录。
     */
    public SessionState getSession() {
        if (!props.isEnabled()) {
            throw new IllegalStateException("po.kingdee adapter 未启用");
        }
        SessionState session = readCache();
        if (session != null && !session.isExpiringSoon(props.getSessionExpireMarginSeconds())) {
            return session;
        }

        // 需要登录。加单飞锁，确保并发请求只有一个真的去调 ERP
        loginLock.lock();
        try {
            // double-check —— 可能排队期间别人已经登完了
            session = readCache();
            if (session != null && !session.isExpiringSoon(props.getSessionExpireMarginSeconds())) {
                return session;
            }
            log.info("[PO-Kingdee] 会话需要刷新, 执行 LoginBySign 签名登录 ...");
            session = doLogin();
            writeCache(session);
            return session;
        } finally {
            loginLock.unlock();
        }
    }

    /** 失效会话缓存（请求返回会话失效时调），下次 getSession 会重新登录 */
    public void invalidate() {
        cachedSession = null;
        if (props.isUseRedisCache() && redisTemplate != null) {
            try {
                redisTemplate.delete(REDIS_KEY);
            } catch (Exception e) {
                log.warn("[PO-Kingdee] 清 Redis 会话缓存失败（忽略）: {}", e.getMessage());
            }
        }
    }

    // ==================================================================
    // 缓存读写
    // ==================================================================

    private SessionState readCache() {
        // 先查进程内
        SessionState s = cachedSession;
        if (s != null && !s.isExpiringSoon(props.getSessionExpireMarginSeconds())) {
            return s;
        }
        // 再查 Redis（多 Pod 场景）
        if (props.isUseRedisCache() && redisTemplate != null) {
            try {
                SessionState fromRedis = redisTemplate.opsForValue().get(REDIS_KEY);
                if (fromRedis != null && !fromRedis.isExpiringSoon(props.getSessionExpireMarginSeconds())) {
                    cachedSession = fromRedis;  // 回填进程内
                    return fromRedis;
                }
            } catch (Exception e) {
                log.warn("[PO-Kingdee] 读 Redis 会话缓存失败（忽略，走登录）: {}", e.getMessage());
            }
        }
        return null;
    }

    private void writeCache(SessionState session) {
        cachedSession = session;
        if (props.isUseRedisCache() && redisTemplate != null) {
            try {
                long ttl = session.getTtlSeconds();
                if (ttl > 0) {
                    redisTemplate.opsForValue().set(REDIS_KEY, session, ttl, TimeUnit.SECONDS);
                }
            } catch (Exception e) {
                log.warn("[PO-Kingdee] 写 Redis 会话缓存失败（忽略）: {}", e.getMessage());
            }
        }
    }

    // ==================================================================
    // 真的登录
    // ==================================================================

    /**
     * 调 ERP LoginBySign 签名登录。失败直接抛，不缓存、不重试。
     * 登录失败 = 配置错或 ERP 挂了，重试没有用。
     *
     * <p>LoginBySign 参数（6 个）：[acctId, username, appId, timestamp, sign, lcid]</p>
     * <p>sign 生成规则：[acctId, username, appId, appSecret, timestamp] 排序 → 拼接 → SHA256 → hex 小写</p>
     */
    private SessionState doLogin() {
        String url = props.getBaseUrl() + LOGIN_PATH;

        // 1. 生成时间戳（秒级，金蝶规范）
        long timestamp = System.currentTimeMillis() / 1000;

        // 2. 生成签名（5 个字符串排序拼接后 SHA256）
        String sign = sha256Sign(
                props.getAcctId(),
                props.getUsername(),
                props.getAppId(),
                props.getAppSecret(),
                String.valueOf(timestamp)
        );
        // 注意：sign 变量绝不进入日志、绝不进异常栈

        // 3. 组装请求 —— 用 parameters 做 key（金蝶官方规范）
        //    参数顺序固定：[acctId, username, appId, timestamp, sign, lcid]
        Map<String, Object> body = Map.of("parameters", List.of(
                props.getAcctId(),
                props.getUsername(),
                props.getAppId(),
                timestamp,
                sign,
                props.getLcid()
        ));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        log.info("[PO-Kingdee] 调用 {} LoginBySign, acctId={}, username={}, appId={}, ts={}",
                props.getBaseUrl(), props.getAcctId(), props.getUsername(), props.getAppId(), timestamp);
        long t0 = System.currentTimeMillis();

        ResponseEntity<String> response;
        try {
            response = restTemplate.exchange(url, HttpMethod.POST, entity, String.class);
        } catch (HttpStatusCodeException e) {
            // HTTP 4xx/5xx —— ERP 明确拒绝，属登录失败而非网络问题
            throw new KingdeeException.LoginFailed(
                    "登录失败 HTTP " + e.getStatusCode().value() + ": "
                            + truncate(e.getResponseBodyAsString(), 200));
        } catch (ResourceAccessException e) {
            throw new KingdeeException.NetworkError("无法连接 ERP: " + e.getMessage(), e);
        } catch (RestClientException e) {
            // 连接被重置等无法归类的情况
            throw new KingdeeException.NetworkError("登录请求异常: " + e.getMessage(), e);
        }

        long elapsed = System.currentTimeMillis() - t0;
        int status = response.getStatusCode().value();
        log.info("[PO-Kingdee] LoginBySign HTTP {}, 耗时 {}ms", status, elapsed);

        // 解析响应体 —— 金蝶登录失败也可能返回 HTTP 200，靠 body 里的 FormId 区分
        String bodyText = response.getBody();
        JsonNode root;
        try {
            root = objectMapper.readTree(bodyText);
        } catch (Exception e) {
            throw new KingdeeException.LoginFailed(
                    "登录响应不是合法 JSON (HTTP " + status + "), body=" + truncate(bodyText, 200));
        }

        if ("KDSServiceError".equals(root.path("FormId").asText())) {
            String errMsg = root.path("Message").asText(
                    root.path("Errors").toString());
            throw new KingdeeException.LoginFailed("金蝶拒绝登录: " + errMsg);
        }

        // 从 Set-Cookie 头抠出所有 Cookie 名值对
        Map<String, String> cookies = extractCookies(response.getHeaders());
        String sessionId = cookies.get("kdservice-sessionid");
        if (sessionId == null || sessionId.isBlank()) {
            throw new KingdeeException.LoginFailed(
                    "登录成功但未返回 kdservice-sessionid Cookie, "
                            + "cookieKeys=" + cookies.keySet()
                            + ", body=" + truncate(bodyText, 200));
        }

        LocalDateTime acquired = LocalDateTime.now();
        LocalDateTime expiresAt = acquired.plusSeconds(props.getSessionMaxLifetimeSeconds());

        return new SessionState(cookies, acquired, expiresAt);
    }

    /**
     * 金蝶 LoginBySign 签名生成：5 个字符串排序 → 拼接 → SHA256 → hex 小写。
     * <p>⚠️ 此方法内部可能短暂持有 appSecret 引用，调用方必须确保返回值不进入日志。</p>
     */
    private static String sha256Sign(String... inputs) {
        try {
            Arrays.sort(inputs);
            String joined = String.join("", inputs);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(joined.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 标配，永远不应该抛；真抛了就是 JVM 坏了
            throw new IllegalStateException("JDK 不支持 SHA-256?", e);
        }
    }

    /** 把 Set-Cookie 头解析成 Map<name, value> */
    private static Map<String, String> extractCookies(HttpHeaders headers) {
        Map<String, String> result = new LinkedHashMap<>();
        List<String> setCookies = headers.get(HttpHeaders.SET_COOKIE);
        if (setCookies == null) return result;
        for (String sc : setCookies) {
            // Set-Cookie 格式：name=value; Path=/; HttpOnly
            String[] parts = sc.split(";");
            String kv = parts[0].trim();
            int eq = kv.indexOf('=');
            if (eq > 0) {
                String name = kv.substring(0, eq).trim();
                String val = kv.substring(eq + 1).trim();
                if (!name.isEmpty()) result.put(name, val);
            }
        }
        return result;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }
}
