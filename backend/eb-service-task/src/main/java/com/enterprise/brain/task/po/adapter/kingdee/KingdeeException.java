package com.enterprise.brain.task.po.adapter.kingdee;

/**
 * 金蝶采购下单适配器异常体系。
 * <p>与现有 {@code KingdeeService.KingdeeApiException} 分离 —— 现有 service 走 ValidateUser 用户名密码登录、
 * 固定 TTL 会话；本 adapter 走 LoginBySign 签名登录、双层缓存、单飞锁，异常分类也更细（写超时/会话失效等）。</p>
 */
public class KingdeeException extends RuntimeException {

    private final String code;

    public KingdeeException(String code, String message) {
        super(message);
        this.code = code;
    }

    public KingdeeException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    // ------------------------------------------------------------------ 子类

    /** 登录失败 —— 签名无效、appId/appSecret 错、账号被禁、账套不存在、ERP 挂了。不应该重试。 */
    public static class LoginFailed extends KingdeeException {
        public LoginFailed(String message) {
            super("ERP_LOGIN_FAILED", message);
        }
    }

    /** 会话失效 —— ERP 踢掉了当前 session，调用方应该 invalidate + 重登 + 重试 1 次。 */
    public static class SessionExpired extends KingdeeException {
        public SessionExpired(String message) {
            super("ERP_SESSION_EXPIRED", message);
        }
    }

    /**
     * 请求超时。
     * <p>{@code write=true} 时 = 写操作超时，结果未知，**绝对不能自动重试**。</p>
     */
    public static class Timeout extends KingdeeException {
        private final boolean write;

        public Timeout(String message, boolean write) {
            super("ERP_TIMEOUT", message);
            this.write = write;
        }

        public boolean isWrite() {
            return write;
        }
    }

    /** ERP 明确拒绝（字段不存在、主数据问题等）—— 单据未生成，修好主数据后可重试。 */
    public static class ValidationFailed extends KingdeeException {
        public ValidationFailed(String message) {
            super("ERP_VALIDATION_FAILED", message);
        }
    }

    /** Save/Submit/Audit 返回失败，但 ERP 明确告诉你单据没建成。 */
    public static class SaveFailed extends KingdeeException {
        public SaveFailed(String message) {
            super("ERP_SAVE_FAILED", message);
        }
    }

    /** 连不上 ERP（DNS、TLS、连接拒绝）。 */
    public static class NetworkError extends KingdeeException {
        public NetworkError(String message, Throwable cause) {
            super("UPSTREAM_UNREACHABLE", message, cause);
        }
    }
}
