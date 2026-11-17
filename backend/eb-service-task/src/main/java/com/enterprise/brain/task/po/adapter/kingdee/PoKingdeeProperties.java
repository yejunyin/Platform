package com.enterprise.brain.task.po.adapter.kingdee;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 金蝶 LoginBySign 签名登录配置（采购下单专用）。
 * <p>与现有 {@link com.enterprise.brain.task.config.KingdeeProperties}（用户名密码登录）
 * 分离，两套配置互不干扰。</p>
 * <p>从 application.yml 加载，前缀 {@code po.kingdee}：</p>
 * <pre>
 * po:
 *   kingdee:
 *     enabled: false               # 采购下单 adapter 开关；false 时不注入 SessionManager Bean
 *     base-url: http://erp.example.com/K3Cloud
 *     acct-id: 100001              # 账套 ID
 *     username: AGENT_INTEGRATION  # 金蝶集成账号
 *     app-id: ${ERP_APP_ID}        # ⚠️ 应用ID，只走环境变量
 *     app-secret: ${ERP_APP_SECRET} # ⚠️ 应用秘钥，只走环境变量
 *     lcid: 2052
 *     session-max-lifetime-seconds: 3600
 *     session-expire-margin-seconds: 300
 *     use-redis-cache: false       # true=Redis 共享层（多 Pod 部署）；false=纯进程内
 * </pre>
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "po.kingdee")
public class PoKingdeeProperties {

    /** 开关 —— false 时采购下单 adapter 不启用（现有 KingdeeService 不受影响） */
    private boolean enabled = false;

    /** 金蝶 WebAPI 基址，如 https://erp.example.com/K3Cloud */
    private String baseUrl;

    /** 账套 ID（数据中心 ID） */
    private String acctId;

    /** 金蝶集成账号（在金蝶 WebAPI 控制台创建的应用账号） */
    private String username;

    /** ⚠️ 应用ID（第三方授权颁发）—— 只应从环境变量注入（如 ${ERP_APP_ID}），绝不硬编码 */
    private String appId;

    /** ⚠️ 应用秘钥 —— 只应从环境变量注入（如 ${ERP_APP_SECRET}），绝不硬编码 */
    private String appSecret;

    /** 语言 ID（2052 简体中文，固定） */
    private int lcid = 2052;

    /** 会话最长存活秒数（金蝶默认约 2h，保守设 3600 = 1h） */
    private long sessionMaxLifetimeSeconds = 3600L;

    /** 提前多少秒标记为「需刷新」，新请求自动换新会话（不等真过期） */
    private long sessionExpireMarginSeconds = 300L;

    /** 多 Pod 部署时是否用 Redis 共享会话缓存；单 Pod false 即可 */
    private boolean useRedisCache = false;

    /** 连接超时毫秒（登录） */
    private int connectTimeoutMs = 10_000;

    /** 读取超时毫秒（读操作） */
    private int readTimeoutMs = 60_000;

    /** 读取超时毫秒（写操作 —— Save/Submit/Audit） */
    private int writeTimeoutMs = 120_000;

    /** 校验配置完整性；enabled=true 且必要字段缺失时抛 IllegalStateException */
    public void validate() {
        if (!enabled) return;
        StringBuilder missing = new StringBuilder();
        if (isBlank(baseUrl)) missing.append(" base-url");
        if (isBlank(acctId)) missing.append(" acct-id");
        if (isBlank(username)) missing.append(" username");
        if (isBlank(appId)) missing.append(" app-id");
        if (isBlank(appSecret)) missing.append(" app-secret");
        if (missing.length() > 0) {
            throw new IllegalStateException(
                    "po.kingdee.enabled=true 但缺少必要配置项:" + missing
                            + "（app-id/app-secret 应从环境变量 ${ERP_APP_ID}/${ERP_APP_SECRET} 注入）");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
