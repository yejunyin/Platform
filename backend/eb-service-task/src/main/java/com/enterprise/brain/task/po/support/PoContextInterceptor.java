package com.enterprise.brain.task.po.support;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.UUID;

/**
 * Skill 包请求的上下文拦截器。
 * <p>职责：把 Skill 包发来的 HTTP Headers 塞进 PoTraceContext（ThreadLocal），
 * 供 Controller / ControllerAdvice 统一取用。</p>
 *
 * <p>关于身份：本拦截器**不验签** Authorization 里的 GUC 令牌——验签需要 GUC 公钥，
 * 本地开发阶段我们用 fake token（POA_DEV_GUC_TOKEN）直接跳过；
 * 生产部署前必须在此处补上 GUC 验签逻辑。</p>
 */
@Slf4j
@Component
public class PoContextInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 只拦截 /api/v1/po/** 和 /api/v1/requisitions 等采购相关路径
        String uri = request.getRequestURI();
        if (!isPoPath(uri)) {
            return true;
        }

        String traceId = request.getHeader("X-Trace-Id");
        if (traceId == null || traceId.isBlank()) {
            traceId = "trc-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        }
        String tenantId = request.getHeader("X-Tenant-Id");
        String authz = request.getHeader("Authorization");
        String skillVersion = request.getHeader("X-Skill-Version");

        // 本地 fake token 场景：authz 里的 Bearer 值就是 dev-token-local-test
        // 生产：Bearer 值是 GUC JWT，需要在此处验签 + 解码 gucUserId
        String gucUserId = null;
        String erpUserNo = null;
        if (authz != null && authz.startsWith("Bearer ")) {
            String token = authz.substring(7).trim();
            // 开发阶段假设 token 格式是 "dev-token-local-test"（fake）
            // 或 "ur-mock-001"（fake token 里直接放 user id）
            if (token.startsWith("ur-") || token.contains("local")) {
                gucUserId = token;  // fake：直接当 user id 用
            } else {
                // TODO 生产：JWT 验签 → 解码 gucUserId
                gucUserId = "unverified-" + token.substring(0, Math.min(6, token.length()));
            }
            // fake 场景：硬编码映射
            erpUserNo = "E1024";
        }

        PoTraceContext.set(new PoTraceContext.Request(
                traceId,
                tenantId == null ? "" : tenantId,
                authz,
                skillVersion == null ? "" : skillVersion,
                gucUserId,
                erpUserNo
        ));

        // 把 traceId 同步回响应头，方便 Skill 包拿到
        response.setHeader("X-Trace-Id", traceId);

        log.debug("[PO] request uri={} traceId={} gucUserId={}", uri, traceId, gucUserId);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        PoTraceContext.clear();
    }

    private static boolean isPoPath(String uri) {
        if (uri == null) return false;
        // 步骤 1-8 全部 PO 模块接口：requisitions / batches / trace / push / health（health 也拦一下透 traceId）
        return uri.startsWith("/api/v1/po")
                || uri.startsWith("/api/v1/requisitions")
                || uri.startsWith("/api/v1/batches")
                || uri.startsWith("/api/v1/trace")
                || uri.startsWith("/api/v1/push")
                || uri.startsWith("/api/v1/health");
    }
}
