package com.enterprise.brain.task.po.adapter.kingdee;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一次有效登录的完整状态 —— 可序列化到 Redis 共享层。
 * <p>保持 JSON 友好：时间用 ISO-8601，Map 字段原样保留。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SessionState implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Cookie 名 → Cookie 值（kdservice-sessionid / ASP.NET_SessionId / ... 等） */
    private Map<String, String> cookies = new LinkedHashMap<>();

    /** 登录成功时间 */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime acquiredAt;

    /** 预期过期时间（我们自己算的，金蝶不告诉我们） */
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime expiresAt;

    // ------------------------------------------------------------------ 业务方法

    /** 距过期已不足（或恰好等于）margin 秒 → 标记为「需刷新」，新请求应该换新会话 */
    public boolean isExpiringSoon(long marginSeconds) {
        LocalDateTime now = LocalDateTime.now();
        return !now.isBefore(expiresAt.minusSeconds(marginSeconds));
    }

    /** 还剩多少秒过期（Redis TTL 用）；已过期或剩余不足 1s 返回 1 */
    public long getTtlSeconds() {
        long remaining = java.time.Duration.between(LocalDateTime.now(), expiresAt).getSeconds();
        return Math.max(remaining, 1L);
    }

    /** 拼装 HTTP Cookie Header 完整值（跟现有 KingdeeService.toCookieHeader() 风格一致） */
    public String toCookieHeader() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** 会话存活秒数（审计用） */
    public long ageSeconds() {
        return java.time.Duration.between(acquiredAt, LocalDateTime.now()).getSeconds();
    }

    /** 会话是否已过期（严格判断） */
    public boolean isExpired() {
        return expiresAt.isBefore(LocalDateTime.now());
    }
}
