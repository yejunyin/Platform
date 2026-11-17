package com.enterprise.brain.task.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.entity.SysRole;
import com.enterprise.brain.task.entity.SysRolePermission;
import com.enterprise.brain.task.mapper.SysRoleMapper;
import com.enterprise.brain.task.mapper.SysRolePermissionMapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 角色定义 CRUD
 */
@RestController
@RequestMapping("/api/v1/system/roles")
@Tag(name = "角色管理", description = "角色定义的增删改查（权限矩阵配置见 /permissions）")
public class RoleController {

    @Resource
    private SysRoleMapper roleMapper;

    @Resource
    private SysRolePermissionMapper rolePermMapper;

    /** 查询所有角色 */
    @GetMapping
    @Operation(summary = "查询所有角色", description = "返回 sys_role 表中所有角色（含内置和自定义）")
    public Result<List<SysRole>> list() {
        return Result.success(roleMapper.selectAll());
    }

    /** 新增角色 */
    @PostMapping
    @Transactional
    @Operation(summary = "新增角色", description = "roleKey 必须为 3-32 位英文小写字母开头，可含数字/下划线。新建角色默认无任何权限。")
    public Result<Void> create(@RequestBody Map<String, String> body) {
        String roleKey = body.get("roleKey");
        String label = body.get("label");
        if (roleKey == null || roleKey.isBlank()) return Result.error(400, "角色标识不能为空");
        if (label == null || label.isBlank()) return Result.error(400, "角色名称不能为空");
        if (!roleKey.matches("^[a-z][a-z0-9_]{2,31}$")) {
            return Result.error(400, "角色标识必须为 3-32 位英文小写字母开头，可含数字/下划线");
        }
        if (roleMapper.selectById(roleKey) != null) return Result.error(400, "角色标识已存在");

        SysRole r = new SysRole();
        r.setRoleKey(roleKey);
        r.setLabel(label);
        r.setDescription(body.get("description"));
        r.setBuiltin(0);
        r.setCreateTime(LocalDateTime.now());
        r.setUpdateTime(LocalDateTime.now());
        roleMapper.insert(r);
        return Result.success();
    }

    /** 更新角色元信息（label/description，不能改 roleKey） */
    @PutMapping("/{roleKey}")
    @Operation(summary = "更新角色")
    public Result<Void> update(@PathVariable String roleKey, @RequestBody Map<String, String> body) {
        SysRole r = roleMapper.selectById(roleKey);
        if (r == null) return Result.error(404, "角色不存在");
        if (body.containsKey("label")) r.setLabel(body.get("label"));
        if (body.containsKey("description")) r.setDescription(body.get("description"));
        r.setUpdateTime(LocalDateTime.now());
        roleMapper.updateById(r);
        return Result.success();
    }

    /** 删除角色（内置角色不可删，有用户在用不可删） */
    @DeleteMapping("/{roleKey}")
    @Transactional
    @Operation(summary = "删除角色")
    public Result<Void> delete(@PathVariable String roleKey) {
        SysRole r = roleMapper.selectById(roleKey);
        if (r == null) return Result.error(404, "角色不存在");
        if (r.getBuiltin() != null && r.getBuiltin() == 1) return Result.error(400, "内置角色不可删除");
        int userCount = roleMapper.countUsersByRole(roleKey);
        if (userCount > 0) return Result.error(400, "有 " + userCount + " 个用户正在使用该角色，请先调整用户角色");

        roleMapper.deleteById(roleKey);
        UpdateWrapper<SysRolePermission> uw = new UpdateWrapper<>();
        uw.eq("role_key", roleKey);
        rolePermMapper.delete(uw);
        return Result.success();
    }
}
