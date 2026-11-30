package com.enterprise.brain.task.wage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 工资核算 - 生产汇报单已报工记录（幂等表）
 * <p>一张汇报单只能一键报工一次。</p>
 */
@Data
@TableName("wage_report_done")
public class WageReportDone implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 汇报单编号（唯一） */
    private String billNo;

    /** 生成的计件复核行数 */
    private Integer paystatCount;

    /** 备注 */
    private String remark;

    /** 操作人 */
    private String operator;

    /** 创建时间 */
    private LocalDateTime createTime;

    // ---- 聚合字段（关联查询带出，非本表列） ----

    /** 物料编码列表（去重，非持久化） */
    @TableField(exist = false)
    private List<String> materialCodes;

    /** 物料名称列表（去重，非持久化，与 materialCodes 一一对应） */
    @TableField(exist = false)
    private List<String> materialNames;

    /** 产品数量列表（非持久化，与 materialCodes/materialNames 一一对应，按物料去重后取原始数量） */
    @TableField(exist = false)
    private List<BigDecimal> materialQtys;
}
