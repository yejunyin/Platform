package com.enterprise.brain.task.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 补退料运行时配置（键值表）—— 替代 application.yml 硬编码，运行时可改
 * 例：material_print_auto_enabled = 1/0  控制质检审核通过后是否自动打印退料标签
 */
@Data
@TableName("DB_MATERIAL_CALL_OPTION")
@Schema(description = "补退料运行时配置")
public class DbMaterialCallOption implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "配置键(主键)")
    private String optionKey;

    @Schema(description = "配置值(字符串，业务层自解析)")
    private String optionValue;

    @Schema(description = "说明")
    private String description;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}
