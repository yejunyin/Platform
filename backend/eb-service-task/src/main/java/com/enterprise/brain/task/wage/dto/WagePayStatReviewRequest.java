package com.enterprise.brain.task.wage.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 计件明细复核（单条）
 */
@Data
public class WagePayStatReviewRequest {

    /** 复核后的工资月份（YYYY-MM），可覆盖按开工时间的归集 */
    @NotBlank(message = "工资月份不能为空")
    private String wageMonth;

    /** 个人金额（可人工覆盖；null 表示不改） */
    private BigDecimal amount;

    private String remark;

    /** 复核人（当前登录账户名） */
    @NotBlank(message = "未获取到当前登录用户，无法复核")
    private String reviewer;

    /** 指定工序名：当同一物料有多条不同工序单价时，复核可指定用哪个工序的单价（null=沿用 paystat 原有工序名匹配） */
    private String processName;
}
