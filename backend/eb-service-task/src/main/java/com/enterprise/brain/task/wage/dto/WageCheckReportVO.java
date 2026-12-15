package com.enterprise.brain.task.wage.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 检验报告列表 VO
 */
@Data
@Schema(description = "检验报告列表VO")
public class WageCheckReportVO {

    private Long id;
    private String taskNo;
    private String materialCode;
    private BigDecimal checkQty;
    private BigDecimal defectQty;
    private BigDecimal qualifiedQty;
    private String checker;
    private String remark;
    private LocalDateTime checkTime;
    private LocalDateTime createTime;

    /** 良率百分比（查询时动态计算） */
    @Schema(description = "良率 %（计算值）")
    private BigDecimal yieldRate;
}
