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
     * 重新计算前物理清空（仅清除未复核行，已复核的保留，避免覆盖复核人/复核时间）
     * @deprecated 全局删除存在重复风险：多工单分批开工时，已复核行被保留但同工单新行重复插入，
     *             改用 {@link #deleteUnreviewedByTaskNo(String)} 按工单精确处理
     */
    @Deprecated
    @Delete("DELETE FROM wage_pay_stat WHERE reviewer IS NULL")
    int deleteUnreviewed();

    /**
     * 全表物理清空（仅在彻底重置工资体系时使用，慎用）
     */
    @Delete("DELETE FROM wage_pay_stat")
    int deleteAllPhysical();

    /**
     * 按生产任务单号精确清除未复核行
     * <p>recalc 按工单逐个重建，确保：已复核行保留 + 同工单未复核行清除 + 重建当前全量</p>
     */
    @Delete("DELETE FROM wage_pay_stat WHERE task_no = #{taskNo} AND reviewer IS NULL")
    int deleteUnreviewedByTaskNo(@Param("taskNo") String taskNo);

    /**
     * 全表物理清空（指定工单，仅彻底重置某工单工资数据时使用）
     */
    @Delete("DELETE FROM wage_pay_stat WHERE task_no = #{taskNo}")
    int deleteAllByTaskNo(@Param("taskNo") String taskNo);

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
            "       entry_user, remark, wage_no, deleted, create_time, update_time " +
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
            "ORDER BY wage_month DESC, group_name, staff_name" +
            "</script>")
    List<WagePayStat> selectStatList(@Param("month") String month,
                                     @Param("groupId") Long groupId,
                                     @Param("keyword") String keyword,
                                     @Param("reviewStatus") String reviewStatus);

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
}
