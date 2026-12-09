package com.enterprise.brain.task.wage.dto;

import lombok.Data;

/**
 * 计件明细重新计算请求
 * <p>三个层级的清除策略（默认都不勾选 → 只清除未复核行）：
 * <ul>
 *   <li>未勾选任何 → 仅清除 reviewer IS NULL 的行（未复核）</li>
 *   <li>clearReviewed=true → 额外清除 reviewer IS NOT NULL 但 wage_no 为空的行（已复核未审核）</li>
 *   <li>clearAudited=true → 额外清除 wage_no 不为空的行（已审核绑定），并同步清理孤儿 wage_record</li>
 * </ul>
 */
@Data
public class WageRecalcRequest {

    /** 操作人（当前登录用户名） */
    private String operator;

    /** 是否清除「已复核但未审核」的明细行 */
    private Boolean clearReviewed;

    /** 是否清除「已审核绑定 wage_no」的明细行（会同步清理孤儿 wage_record） */
    private Boolean clearAudited;

    /**
     * 工资月份（格式 YYYY-MM），只重建该月份的工单数据。
     * <p>为空时重建全部月份（行为不变）；指定后只处理 start_time 属于该月份的 wage_material。</p>
     */
    private String month;
}
