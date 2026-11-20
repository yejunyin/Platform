package com.enterprise.brain.task.wage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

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
}
