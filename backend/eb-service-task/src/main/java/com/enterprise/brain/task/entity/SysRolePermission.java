package com.enterprise.brain.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 角色-大目录权限 (sys_role_permission)
 * <p>以大目录（dashboard/task/qms/wage/system）为分割点。</p>
 */
@Data
@TableName("sys_role_permission")
@Schema(description = "角色大目录权限")
public class SysRolePermission implements Serializable {

    @TableId(type = IdType.AUTO)
    @Schema(description = "主键ID")
    private Long id;

    @Schema(description = "角色 key：admin/manager/operator/viewer/guest")
    private String roleKey;

    @Schema(description = "大目录 key：dashboard/task/qms/wage/system")
    private String domainKey;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;
}
