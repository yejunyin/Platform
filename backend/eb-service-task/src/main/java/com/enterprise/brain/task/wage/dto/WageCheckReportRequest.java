package com.enterprise.brain.task.wage.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 检验报告录入请求
 */
@Data
@Schema(description = "检验报告录入请求")
public class WageCheckReportRequest {

    @NotBlank(message = "生产任务单号不能为空")
    @Schema(description = "生产任务单号", requiredMode = Schema.RequiredMode.REQUIRED)
    private String taskNo;

    @Schema(description = "物料编码（可选，空表示整单检验）")
    private String materialCode;

    @NotNull(message = "检验数量不能为空")
    @DecimalMin(value = "0", inclusive = false, message = "检验数量必须大于 0")
    @Schema(description = "本次检验数量", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal checkQty;

    @NotNull(message = "不良数量不能为空")
    @DecimalMin(value = "0", message = "不良数量不能为负数")
    @Schema(description = "本次不良数量", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal defectQty;

    @Schema(description = "检验员")
    private String checker;

    @Schema(description = "备注")
    private String remark;
}
