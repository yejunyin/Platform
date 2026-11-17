package com.enterprise.brain.task.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.entity.SysUser;
import com.enterprise.brain.task.mapper.SysUserMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 用户管理接口（admin 权限）
 */
@RestController
@RequestMapping("/api/v1/system/users")
@Tag(name = "用户管理", description = "用户 CRUD / 分配角色 / 重置密码")
public class UserController {

    @Resource
    private SysUserMapper sysUserMapper;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    /** 分页 + 关键字查询 */
    @GetMapping("/page")
    @Operation(summary = "分页查询用户", description = "支持关键字（工号/姓名）、状态、角色筛选")
    public Result<Map<String, Object>> page(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String role) {

        StringBuilder sql = new StringBuilder(
                "SELECT * FROM sys_user WHERE deleted = 0");
        List<Object> params = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (username LIKE CONCAT('%', #{keyword}, '%') OR real_name LIKE CONCAT('%', #{keyword}, '%'))");
        }
        if (status != null) {
            sql.append(" AND status = #{status}");
        }
        if (role != null && !role.isBlank()) {
            sql.append(" AND role = #{role}");
        }

        // 简单分页（SQL Server 用 OFFSET FETCH）
        int total = sysUserMapper.selectCount(null).intValue();
        List<SysUser> list = sysUserMapper.selectList(null);

        // 内存筛选 + 分页（演示用，后续可换 MyBatis-Plus 分页插件）
        List<SysUser> filtered = list.stream()
                .filter(u -> u.getDeleted() == null || u.getDeleted() == 0)
                .filter(u -> keyword == null || keyword.isBlank()
                        || (u.getUsername() != null && u.getUsername().contains(keyword))
                        || (u.getRealName() != null && u.getRealName().contains(keyword)))
                .filter(u -> status == null || Objects.equals(u.getStatus(), status))
                .filter(u -> role == null || role.isBlank() || Objects.equals(u.getRole(), role))
                .toList();

        int fromIndex = (pageNum - 1) * pageSize;
        int toIndex = Math.min(fromIndex + pageSize, filtered.size());
        List<SysUser> paged = fromIndex >= filtered.size() ? Collections.emptyList()
                : filtered.subList(fromIndex, toIndex);

        // 脱敏：返回时去掉 password
        List<Map<String, Object>> voList = paged.stream().map(u -> toVO(u)).toList();

        Map<String, Object> data = new HashMap<>();
        data.put("list", voList);
        data.put("total", filtered.size());
        data.put("pageNum", pageNum);
        data.put("pageSize", pageSize);
        data.put("totalPages", (filtered.size() + pageSize - 1) / pageSize);
        return Result.success(data);
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询单个用户")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        SysUser u = sysUserMapper.selectById(id);
        if (u == null || (u.getDeleted() != null && u.getDeleted() == 1)) {
            return Result.error(400, "用户不存在");
        }
        return Result.success(toVO(u));
    }

    @PostMapping
    @Operation(summary = "新增用户")
    public Result<Long> create(@RequestBody Map<String, Object> body) {
        String username = (String) body.get("username");
        String realName = (String) body.get("realName");
        String password = (String) body.getOrDefault("password", "123456");
        String role = (String) body.getOrDefault("role", "operator");

        if (username == null || username.isBlank()) return Result.error(400, "工号不能为空");
        if (realName == null || realName.isBlank()) return Result.error(400, "姓名不能为空");

        // 工号唯一校验
        SysUser exist = sysUserMapper.selectByUsername(username.trim());
        if (exist != null && (exist.getDeleted() == null || exist.getDeleted() == 0)) {
            return Result.error(400, "工号已存在");
        }

        SysUser user = new SysUser();
        user.setUsername(username.trim());
        user.setRealName(realName.trim());
        user.setPassword(encoder.encode(password));
        user.setRole(role);
        user.setEmail((String) body.get("email"));
        user.setPhone((String) body.get("phone"));
        user.setStatus(body.get("status") != null ? ((Number) body.get("status")).intValue() : 1);
        user.setDeleted(0);
        user.setCreateTime(LocalDateTime.now());
        user.setUpdateTime(LocalDateTime.now());

        // 主键应用层赋值
        Long maxId = sysUserMapper.selectMaxId();
        user.setId((maxId == null ? 0L : maxId) + 1);

        sysUserMapper.insert(user);
        return Result.success(user.getId());
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新用户（不含密码）")
    public Result<Void> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        SysUser u = sysUserMapper.selectById(id);
        if (u == null || (u.getDeleted() != null && u.getDeleted() == 1)) {
            return Result.error(400, "用户不存在");
        }
        if (body.containsKey("realName")) u.setRealName((String) body.get("realName"));
        if (body.containsKey("role")) u.setRole((String) body.get("role"));
        if (body.containsKey("email")) u.setEmail((String) body.get("email"));
        if (body.containsKey("phone")) u.setPhone((String) body.get("phone"));
        if (body.containsKey("status")) u.setStatus(((Number) body.get("status")).intValue());
        u.setUpdateTime(LocalDateTime.now());
        sysUserMapper.updateById(u);
        return Result.success();
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除用户（软删除）")
    public Result<Void> delete(@PathVariable Long id) {
        int rows = sysUserMapper.softDeleteById(id);
        if (rows == 0) return Result.error(400, "用户不存在或已删除");
        return Result.success();
    }

    @PutMapping("/{id}/reset-password")
    @Operation(summary = "重置密码", description = "重置为 123.321")
    public Result<String> resetPassword(@PathVariable Long id,
                                       @RequestBody(required = false) Map<String, String> body) {
        SysUser u = sysUserMapper.selectById(id);
        if (u == null || (u.getDeleted() != null && u.getDeleted() == 1)) {
            return Result.error(400, "用户不存在");
        }
        String newPwd = (body != null && body.get("newPassword") != null) ? body.get("newPassword") : "123.321";
        u.setPassword(encoder.encode(newPwd));
        u.setUpdateTime(LocalDateTime.now());
        sysUserMapper.updateById(u);
        return Result.success("密码已重置");
    }

    /** 实体 → VO（去掉 password） */
    private Map<String, Object> toVO(SysUser u) {
        Map<String, Object> vo = new HashMap<>();
        vo.put("id", u.getId());
        vo.put("username", u.getUsername());
        vo.put("realName", u.getRealName());
        vo.put("email", u.getEmail());
        vo.put("phone", u.getPhone());
        vo.put("avatar", u.getAvatar());
        vo.put("deptId", u.getDeptId());
        vo.put("role", u.getRole());
        vo.put("status", u.getStatus());
        vo.put("deleted", u.getDeleted());
        vo.put("dingdingId", u.getDingdingId());
        vo.put("createTime", u.getCreateTime());
        vo.put("updateTime", u.getUpdateTime());
        return vo;
    }
}
