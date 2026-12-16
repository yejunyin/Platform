package com.enterprise.brain.task.wage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 工资核算 - 检验报告（wage_check_report）
 */
@Data
@TableName("wage_check_report")
@Schema(description = "工资核算-检验报告")
public class WageCheckReport implements Serializable {

    private static final long serialVersionUID = 1L;

    /** SQL Server IDENTITY 自增列，必须 AUTO 让 INSERT 不带 id */
    @TableId(type = IdType.AUTO)
    private Long id;

    @Schema(description = "生产任务单号")
    private String taskNo;

    @Schema(description = "物料编码（可选，空表示整单检验）")
    private String materialCode;

    @Schema(description = "本次检验数量")
    private BigDecimal checkQty;

    @Schema(description = "本次不良数量")
    private BigDecimal defectQty;

    @Schema(description = "合格数量 = checkQty - defectQty")
    private BigDecimal qualifiedQty;

    @Schema(description = "检验员")
    private String checker;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "检验时间")
    private LocalDateTime checkTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
