package com.enterprise.brain.task.controller;

import com.enterprise.brain.common.result.Result;
import com.enterprise.brain.task.entity.SysRolePermission;
import com.enterprise.brain.task.mapper.SysRolePermissionMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 角色-权限配置接口
 * <p>
 * domain_key 字段同时兼容：
 *   - 旧版大目录（dashboard/task/qms/wage/system）
 *   - 新版子目录（wage:report、task:pending、system:permissions 等）
 * 前端保存时写入子目录 key；查询时自动将旧版大目录展开。
 * </p>
 */
@RestController
@RequestMapping("/api/v1/system/permissions")
@Tag(name = "权限配置", description = "按角色配置可访问的大目录（dashboard/task/qms/wage/system）")
public class PermissionController {

    @Resource
    private SysRolePermissionMapper rolePermMapper;

    /** 查询完整权限矩阵 */
    @GetMapping("")
    @Operation(summary = "查询完整权限矩阵", description = "返回所有角色及其可访问的大目录集合")
    public Result<Map<String, List<String>>> matrix() {
        List<SysRolePermission> all = rolePermMapper.selectList(null);
        Map<String, List<String>> matrix = new LinkedHashMap<>();
        for (SysRolePermission rp : all) {
            matrix.computeIfAbsent(rp.getRoleKey(), k -> new ArrayList<>())
                    .add(rp.getDomainKey());
        }
        return Result.success(matrix);
    }

    /** 覆盖保存完整权限矩阵（先删后插，幂等） */
    @PutMapping("")
    @Transactional
    @Operation(summary = "保存完整权限矩阵", description = "入参 { roleKey: [domainKey,...], ... }。会覆盖已有配置。admin 强制拥有全部目录。")
    public Result<Void> saveMatrix(@RequestBody Map<String, List<String>> matrix) {
        // 强制：所有角色必须包含 dashboard（工作台是默认权限，不可取消）
        for (Map.Entry<String, List<String>> e : matrix.entrySet()) {
            if (e.getValue() == null) continue;
            if (!e.getValue().contains("dashboard")) {
                e.getValue().add("dashboard");
            }
        }
        // 校验 admin 必须包含 system（强制）
        List<String> adminDomains = matrix.get("admin");
        if (adminDomains != null && !adminDomains.contains("system")) {
            adminDomains.add("system");
        }

        // 先清空再批量插入
        rolePermMapper.delete(null);
        for (Map.Entry<String, List<String>> e : matrix.entrySet()) {
            if (e.getValue() == null) continue;
            Set<String> dedup = new LinkedHashSet<>(e.getValue());
            for (String domain : dedup) {
                SysRolePermission rp = new SysRolePermission();
                rp.setRoleKey(e.getKey());
                rp.setDomainKey(domain);
                rp.setCreateTime(LocalDateTime.now());
                rolePermMapper.insert(rp);
            }
        }
        return Result.success();
    }

    /** 给某个角色添加某个目录权限 */
    @PostMapping("/{roleKey}/{domainKey}")
    @Operation(summary = "添加角色权限")
    public Result<Void> add(@PathVariable String roleKey, @PathVariable String domainKey) {
        QueryWrapper<SysRolePermission> qw = new QueryWrapper<>();
        qw.eq("role_key", roleKey).eq("domain_key", domainKey);
        if (rolePermMapper.selectCount(qw) > 0) {
            return Result.success(); // 已存在，幂等
        }
        SysRolePermission rp = new SysRolePermission();
        rp.setRoleKey(roleKey);
        rp.setDomainKey(domainKey);
        rp.setCreateTime(LocalDateTime.now());
        rolePermMapper.insert(rp);
        return Result.success();
    }

    /** 移除某个角色的某个目录权限 */
    @DeleteMapping("/{roleKey}/{domainKey}")
    @Operation(summary = "移除角色权限")
    public Result<Void> remove(@PathVariable String roleKey, @PathVariable String domainKey) {
        UpdateWrapper<SysRolePermission> uw = new UpdateWrapper<>();
        uw.eq("role_key", roleKey).eq("domain_key", domainKey);
        rolePermMapper.delete(uw);
        return Result.success();
    }

    /** 查询指定角色的权限 */
    @GetMapping("/{roleKey}")
    @Operation(summary = "查询指定角色的权限")
    public Result<List<String>> byRole(@PathVariable String roleKey) {
        return Result.success(rolePermMapper.selectDomainsByRole(roleKey));
    }
}
