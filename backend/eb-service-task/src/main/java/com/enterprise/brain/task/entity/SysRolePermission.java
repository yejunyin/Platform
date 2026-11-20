package com.enterprise.brain.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 角色-权限 (sys_role_permission)
 * <p>domain_key 存储格式：</p>
 * <ul>
 *   <li>旧版：大目录 key（dashboard/task/qms/wage/system）</li>
 *   <li>新版：子目录 key（如 wage:report、task:pending、system:permissions）</li>
 * </ul>
 * <p>前端会自动将旧版大目录 key 展开为对应的所有子目录 key。</p>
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
