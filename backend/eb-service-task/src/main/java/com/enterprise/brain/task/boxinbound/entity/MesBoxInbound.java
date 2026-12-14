package com.enterprise.brain.task.boxinbound.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * MES 生产订单逐箱绑箱入库单头（mes_box_inbound）
 */
@Data
@TableName("mes_box_inbound")
@Schema(description = "MES 按箱入库单头")
public class MesBoxInbound implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    @Schema(description = "MES 入库单号")
    private String billNo;

    @Schema(description = "生产订单号")
    private String productionNo;

    @Schema(description = "产品编码")
    private String productCode;

    @Schema(description = "产品名称")
    private String productName;

    @Schema(description = "生产订单总数量")
    private BigDecimal orderTotalQty;

    @Schema(description = "每箱数量")
    private BigDecimal boxQtyPer;

    @Schema(description = "总箱数")
    private Integer boxCount;

    @Schema(description = "已绑箱数")
    private Integer boundCount;

    @Schema(description = "状态：draft/binding/bound/pushed/failed")
    private String status;

    @Schema(description = "推送成功/失败消息")
    private String message;

    @Schema(description = "发给 WMS 的 RequestId")
    private String requestId;

    @Schema(description = "WMS 返回任务号")
    private String wmsTaskNo;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;

    @TableField(exist = false)
    @Schema(description = "装箱明细行")
    private List<MesBoxInboundDetail> details;
}
