package com.enterprise.brain.task.boxinbound.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * MES 装箱明细（mes_box_inbound_detail）
 */
@Data
@TableName("mes_box_inbound_detail")
@Schema(description = "MES 装箱明细")
public class MesBoxInboundDetail implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    @Schema(description = "入库单头ID")
    private Long inboundId;

    @Schema(description = "箱序号（1,2,3...）")
    private Integer boxNo;

    @Schema(description = "料箱编码（扫描后绑定）")
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String boxCode;

    @Schema(description = "条码（扫描后绑定）")
    private String barcode;

    @Schema(description = "物料编码")
    private String materialCode;

    @Schema(description = "物料名称")
    private String materialName;

    @Schema(description = "合格数量")
    private BigDecimal goodQty;

    @Schema(description = "单位编码")
    private String unitCode;

    @Schema(description = "批次号")
    private String batchCode;

    @Schema(description = "计划跟踪号")
    private String planTrackingNo;

    @Schema(description = "生产日期")
    private LocalDate productionDate;

    @Schema(description = "绑箱时间")
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime boundTime;

    @Schema(description = "是否已推送WMS")
    private Integer pushed;

    @Schema(description = "来源库位（推送到WMS时记录，下次重推可复用）")
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String sourceLocation;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;
}
