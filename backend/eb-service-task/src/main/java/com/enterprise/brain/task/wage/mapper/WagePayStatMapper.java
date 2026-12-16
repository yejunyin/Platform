package com.enterprise.brain.task.wage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface WagePayStatMapper extends BaseMapper<WagePayStat> {

    /**
     * 按工单精确清除 —— 策略化删除
     * <p>删除条件固定包含 reviewer IS NULL（未复核），其余由 clearReviewed / clearAudited 决定：
     * <ul>
     *   <li>clearReviewed=true  → 额外删 reviewer IS NOT NULL 但 wage_no 为空（已复核未审核）</li>
     *   <li>clearAudited=true    → 额外删 wage_no 不为空（已审核绑定）</li>
     * </ul>
     */
    @Delete("<script>" +
            "DELETE FROM wage_pay_stat WHERE task_no = #{taskNo} AND deleted = 0 " +
            "AND (reviewer IS NULL " +
            "<if test='clearReviewed'> OR (reviewer IS NOT NULL AND (wage_no IS NULL OR wage_no = ''))</if>" +
            "<if test='clearAudited'> OR (wage_no IS NOT NULL AND wage_no != '')</if>" +
            ")" +
            "</script>")
    int deleteByTaskNoWithPolicy(@Param("taskNo") String taskNo,
                                @Param("clearReviewed") boolean clearReviewed,
                                @Param("clearAudited") boolean clearAudited);

    /**
     * 查询指定工单下所有被 wage_no 绑定了的明细涉及的 wage_no 列表
     * <p>用于 clearAudited 时收集孤儿 wage_record 的清理目标</p>
     */
    @Select("SELECT DISTINCT wage_no FROM wage_pay_stat WHERE task_no = #{taskNo} " +
            "AND wage_no IS NOT NULL AND wage_no != '' AND deleted = 0")
    List<String> selectWageNosByTaskNo(@Param("taskNo") String taskNo);

    /**
     * 检查指定 wage_no 在 paystat 表中是否还有剩余明细（清理 wage_record 前的兜底检查）
     */
    @Select("SELECT COUNT(*) FROM wage_pay_stat WHERE wage_no = #{wageNo} AND deleted = 0")
    int countByWageNo(@Param("wageNo") String wageNo);

    /** 全表物理清空（仅彻底重置工资体系时使用，慎用） */
    @Delete("DELETE FROM wage_pay_stat")
    int deleteAllPhysical();

    /**
     * 已出现过的工资月份（倒序，供下拉）
     */
    @Select("SELECT DISTINCT wage_month FROM wage_pay_stat WHERE deleted = 0 ORDER BY wage_month DESC")
    List<String> selectDistinctMonths();

    /**
     * 列表查询（粗筛，列级排序/筛选在前端完成，与原单文件版口径一致）
     * <p>注意：手写 @Select 不识别 @TableField，sub_material_code 必须 AS material_code
     * 让 map-underscore-to-camel-case 自动映射到 Java 属性 materialCode。</p>
     */
    @Select("<script>" +
            "SELECT id, wage_month, task_no, group_id, group_name, staff_name, staff_no, job_type, " +
            "       product_name, unit, work_price, qty, amount, start_time, process_name, " +
            "       sub_material_code AS material_code, sub_material_name, sub_qty, sub_price, " +
            "       detail_amount, group_amount, coef, share_ratio, reviewer, review_time, " +
            "       entry_user, remark, wage_no, instock_qty, defect_qty, deleted, create_time, update_time " +
            "FROM wage_pay_stat WHERE deleted = 0 " +
            "<if test='month != null and month != \"\"'> AND wage_month = #{month} </if>" +
            "<if test='groupId != null'> AND group_id = #{groupId} </if>" +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  AND (staff_name LIKE '%' + #{keyword} + '%' OR staff_no LIKE '%' + #{keyword} + '%' " +
            "       OR task_no LIKE '%' + #{keyword} + '%' OR product_name LIKE '%' + #{keyword} + '%' " +
            "       OR sub_material_name LIKE '%' + #{keyword} + '%' OR job_type LIKE '%' + #{keyword} + '%' " +
            "       OR sub_material_code LIKE '%' + #{keyword} + '%') " +
            "</if>" +
            "<if test='reviewStatus != null and reviewStatus == \"reviewed\"'> AND reviewer IS NOT NULL </if>" +
            "<if test='reviewStatus != null and reviewStatus == \"unreviewed\"'> AND reviewer IS NULL </if>" +
            "ORDER BY create_time DESC, wage_month DESC, group_name" +
            "</script>")
    List<WagePayStat> selectStatList(@Param("month") String month,
                                     @Param("groupId") Long groupId,
                                     @Param("keyword") String keyword,
                                     @Param("reviewStatus") String reviewStatus);

    /**
     * 查需要同步入库数量的行：instock_qty IS NULL 或 = 0 的才去查金蝶，
     * 已经 > 0 的视为已锁定（入库数量不会再变），跳过。
     */
    @Select("SELECT id, task_no, sub_material_code AS material_code, instock_qty " +
            "FROM wage_pay_stat WHERE deleted = 0 " +
            "AND task_no IS NOT NULL AND sub_material_code IS NOT NULL " +
            "AND (instock_qty IS NULL OR instock_qty = 0)")
    List<WagePayStat> selectListForInstockSync();

    /**
     * 工资驳回时回滚：清空指定月份+工号下所有已复核明细的 reviewer/review_time **及 wage_no**
     * <p>回到计件复核的"未复核"状态，工资表 wage_record 同步删除（孤儿清理）</p>
     */
    @Update("UPDATE wage_pay_stat SET reviewer = NULL, review_time = NULL, wage_no = NULL " +
            "WHERE wage_month = #{month} AND staff_no = #{staffNo} AND deleted = 0")
    int resetReviewerByMonthAndStaff(@Param("month") String month, @Param("staffNo") String staffNo);

    /**
     * 审核通过时：绑定新 wage_no 到"已复核但还没绑定 wage_no"的计件明细
     * <p>把同一月份+同一工号下所有 reviewer 不为空、wage_no 为空的明细，绑定到新生成的工资单号</p>
     */
    @Update("UPDATE wage_pay_stat SET wage_no = #{wageNo} " +
            "WHERE wage_month = #{month} AND staff_no = #{staffNo} " +
            "  AND reviewer IS NOT NULL AND wage_no IS NULL AND deleted = 0")
    int bindWageNoForUnboundReviewed(@Param("wageNo") String wageNo,
                                     @Param("month") String month,
                                     @Param("staffNo") String staffNo);

    /**
     * 驳回已审核批次：清空指定 wage_no 下所有明细的 wage_no（回到未绑定状态，等待重新审核）
     * <p>注意：只清 wage_no，不清 reviewer —— 复核状态保留，只有审核绑定关系解除</p>
     */
    @Update("UPDATE wage_pay_stat SET wage_no = NULL WHERE wage_no = #{wageNo} AND deleted = 0")
    int clearWageNoByWageNo(@Param("wageNo") String wageNo);

    /**
     * 一键复核 —— 计数：未复核 + 单价>0 + 入库数量已同步 + 入库数量 = 报工数量
     */
    @Select("SELECT COUNT(*) FROM wage_pay_stat WHERE deleted = 0 AND reviewer IS NULL " +
            "AND work_price > 0 AND instock_qty IS NOT NULL AND instock_qty = qty")
    int countForAutoReview();

    /**
     * 一键复核 —— 执行批量复核
     * <p>条件：reviewer IS NULL + work_price > 0 + instock_qty = qty</p>
     */
    @Update("UPDATE wage_pay_stat SET reviewer = #{reviewer}, review_time = GETDATE() " +
            "WHERE deleted = 0 AND reviewer IS NULL " +
            "AND work_price > 0 AND instock_qty IS NOT NULL AND instock_qty = qty")
    int autoReview(@Param("reviewer") String reviewer);

    /**
     * 按 task_no + material_code 精确累加 defect_qty
     */
    @Update("UPDATE wage_pay_stat SET defect_qty = ISNULL(defect_qty, 0) + #{defectQty} " +
            "WHERE task_no = #{taskNo} AND sub_material_code = #{materialCode} AND deleted = 0")
    int accumulateDefectQty(@Param("taskNo") String taskNo,
                            @Param("materialCode") String materialCode,
                            @Param("defectQty") java.math.BigDecimal defectQty);

    /**
     * 仅按 task_no 累加 defect_qty（未指定 materialCode 时整单所有行都加）
     */
    @Update("UPDATE wage_pay_stat SET defect_qty = ISNULL(defect_qty, 0) + #{defectQty} " +
            "WHERE task_no = #{taskNo} AND deleted = 0")
    int accumulateDefectQtyByTaskNo(@Param("taskNo") String taskNo,
                                    @Param("defectQty") java.math.BigDecimal defectQty);
}
