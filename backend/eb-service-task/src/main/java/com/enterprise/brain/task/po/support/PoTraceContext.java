package com.enterprise.brain.task.po.support;

/**
 * 当前请求的调用上下文 —— 线程隔离。
 * <p>从 Skill 包发来的 HTTP Header 解析得到，贯穿 Interceptor → Controller → ControllerAdvice。
 * 线程结束自动清理（Interceptor 的 afterCompletion 里清除 ThreadLocal）。</p>
 */
public class PoTraceContext {

    private static final ThreadLocal<Request> CURRENT = new ThreadLocal<>();

    public static void set(Request req) {
        CURRENT.set(req);
    }

    public static Request get() {
        return CURRENT.get();
    }

    /** ControllerAdvice 用：error.traceId 要能透传给 Skill 包 */
    public static String traceId() {
        Request r = CURRENT.get();
        return r == null ? "" : r.traceId;
    }

    /** ControllerAdvice 用：error.details 里可附上 tenantId 方便排查 */
    public static String tenantId() {
        Request r = CURRENT.get();
        return r == null ? "" : r.tenantId;
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** 来自 Skill 包的一次请求 */
    public record Request(
            String traceId,           // X-Trace-Id
            String tenantId,          // X-Tenant-Id
            String authorization,     // Authorization 头原样（ControllerAdvice 里脱敏）
            String skillVersion,      // X-Skill-Version
            String gucUserId,         // 从 Authorization Bearer 里解码出的 GUC user id（fake token 时是 null）
            String erpUserNo          // GUC → ERP 用户映射（fake token 时是 null）
    ) {
    }
}
