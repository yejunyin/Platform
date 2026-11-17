package com.enterprise.brain.task.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.entity.SysUser;
import com.enterprise.brain.task.mapper.SysRolePermissionMapper;
import com.enterprise.brain.task.mapper.SysUserMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 登录鉴权接口
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "登录鉴权", description = "用户登录 / 当前用户信息 / 登出")
public class AuthController {

    @Resource
    private SysUserMapper sysUserMapper;

    @Resource
    private SysRolePermissionMapper rolePermMapper;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Value("${enterprise-brain.auth.token-ttl-seconds:28800}")
    private long tokenTtlSeconds;

    /** 内存 token → user 映射（单机演示用，后续可换 JWT / Redis） */
    private final Map<String, SysUser> tokenStore = new java.util.concurrent.ConcurrentHashMap<>();

    @PostMapping("/login")
    @Operation(summary = "账号密码登录", description = "校验账号密码，返回 token 和用户信息（含角色和权限）")
    public Result<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return Result.error(400, "账号和密码不能为空");
        }

        // 支持用 工号(username) 或 真实姓名(real_name) 登录
        SysUser user = sysUserMapper.selectByUsername(username.trim());
        if (user == null) {
            user = sysUserMapper.selectByRealName(username.trim());
        }
        if (user == null || user.getDeleted() != null && user.getDeleted() == 1) {
            return Result.error(400, "账号或姓名不存在");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            return Result.error(403, "账号已被停用，请联系管理员");
        }

        // BCrypt 校验
        if (!encoder.matches(password, user.getPassword())) {
            return Result.error(401, "密码错误");
        }

        // 生成 token
        String token = "eb-" + UUID.randomUUID().toString().replace("-", "");
        tokenStore.put(token, user);

        // 查询用户可访问的大目录
        String role = user.getRole() != null ? user.getRole() : "operator";
        List<String> domains = rolePermMapper.selectDomainsByRole(role);

        // 构造返回
        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("id", user.getId());
        userInfo.put("username", user.getUsername());
        userInfo.put("realName", user.getRealName());
        userInfo.put("email", user.getEmail());
        userInfo.put("phone", user.getPhone());
        userInfo.put("avatar", user.getAvatar());
        userInfo.put("deptId", user.getDeptId());
        userInfo.put("role", role);

        Map<String, Object> data = new HashMap<>();
        data.put("token", token);
        data.put("tokenType", "Bearer");
        data.put("expiresIn", tokenTtlSeconds);
        data.put("userInfo", userInfo);
        data.put("accessibleDomains", domains);

        return Result.success("登录成功", data);
    }

    @GetMapping("/me")
    @Operation(summary = "当前登录用户信息", description = "根据 token 返回当前用户（含角色和权限）")
    public Result<Map<String, Object>> me(@RequestHeader(value = "Authorization", required = false) String auth) {
        SysUser user = resolveUser(auth);
        if (user == null) return Result.error(401, "未登录或 token 无效");

        String role = user.getRole() != null ? user.getRole() : "operator";
        List<String> domains = rolePermMapper.selectDomainsByRole(role);

        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("id", user.getId());
        userInfo.put("username", user.getUsername());
        userInfo.put("realName", user.getRealName());
        userInfo.put("email", user.getEmail());
        userInfo.put("phone", user.getPhone());
        userInfo.put("avatar", user.getAvatar());
        userInfo.put("deptId", user.getDeptId());
        userInfo.put("role", role);

        Map<String, Object> data = new HashMap<>();
        data.put("userInfo", userInfo);
        data.put("accessibleDomains", domains);
        return Result.success(data);
    }

    @PostMapping("/logout")
    @Operation(summary = "登出", description = "使当前 token 失效")
    public Result<Void> logout(@RequestHeader(value = "Authorization", required = false) String auth) {
        String token = extractToken(auth);
        if (token != null) tokenStore.remove(token);
        return Result.success();
    }

    /** 从 Authorization 头提取用户（无 Token 返回 null） */
    public SysUser resolveUser(String authHeader) {
        String token = extractToken(authHeader);
        if (token == null) return null;
        return tokenStore.get(token);
    }

    private String extractToken(String authHeader) {
        if (authHeader == null) return null;
        String trimmed = authHeader.trim();
        if (trimmed.startsWith("Bearer ")) trimmed = trimmed.substring(7).trim();
        return trimmed.isBlank() ? null : trimmed;
    }
}
