package com.enterprise.brain.task.config;

import com.enterprise.brain.task.controller.AuthController;
import com.enterprise.brain.task.entity.SysUser;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 全局登录态拦截器：
 * 1. 校验 Authorization 头中的 token 是否有效（Redis 存在性校验）
 * 2. 每次校验成功后自动续期 token TTL（滑动过期，30 分钟内有任何操作都重新计时）
 * 3. 校验失败返回 401 JSON，前端 axios 拦截器收到后清 token 跳登录
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Resource
    private AuthController authController;

    /**
     * 可选校验模式：
     * - 登录/登出接口：永远放行（不受 token 影响）
     * - 其他接口：带了 Authorization 头 → 必须校验；不带 → 放行（外部系统调用）
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;

        // 登录/登出接口永远放行（前端可能带了上一次残留的旧 token）
        String uri = request.getRequestURI();
        if (uri.contains("/auth/login") || uri.contains("/auth/logout")) return true;

        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || authHeader.isBlank()) {
            // 外部系统调用，不带 token，直接放行
            return true;
        }

        // 带了 Authorization 头 → 必须校验
        SysUser user = authController.resolveUser(authHeader);
        if (user == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":401,\"message\":\"登录已过期，请重新登录\"}");
            return false;
        }

        request.setAttribute("currentUser", user);
        return true;
    }
}
