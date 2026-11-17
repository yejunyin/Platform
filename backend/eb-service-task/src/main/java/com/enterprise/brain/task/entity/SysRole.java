package com.enterprise.brain.task.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 角色定义 (sys_role)
 */
@Data
@TableName("sys_role")
@Schema(description = "角色定义")
public class SysRole implements Serializable {

    @TableId
    @Schema(description = "角色 key（唯一标识，英文小写，如 admin / manager）")
    private String roleKey;

    @Schema(description = "显示名称（中文）")
    private String label;

    @Schema(description = "角色描述")
    private String description;

    @Schema(description = "是否内置（内置角色不可删除）：1 是 0 否")
    private Integer builtin;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}
