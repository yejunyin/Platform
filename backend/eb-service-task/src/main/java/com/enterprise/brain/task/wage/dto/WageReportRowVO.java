package com.enterprise.brain.task.wage.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 生产汇报单行（金蝶 PRD_RptOutput 查询结果）
 */
@Data
public class WageReportRowVO {
    /** 汇报单编号（表头） */
    private String reportBillNo;
    /** 汇报日期 */
    private String reportDate;
    /** 生产订单号 */
    private String moBillNo;
    /** 单据状态 */
    private String docStatus;

    // --- 分录 ---
    /** 行号 */
    private Integer entrySeq;
    /** 物料编码 */
    private String materialCode;
    /** 物料名称 */
    private String materialName;
    /** 规格型号 */
    private String model;
    /** 组织（生产组织） */
    private String orgName;
    /** 汇报数量 */
    private BigDecimal reportQty;
    /** 单位 */
    private String unitName;
    /** 工序名称 */
    private String operName;
    /** 入库仓库 */
    private String stockName;
    /** 生产车间 */
    private String workshop;
}
