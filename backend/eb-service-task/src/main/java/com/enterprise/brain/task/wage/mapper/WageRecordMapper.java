package com.enterprise.brain.task.wage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.enterprise.brain.task.wage.entity.WageRecord;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface WageRecordMapper extends BaseMapper<WageRecord> {

    /**
     * 按 wage_no 物理删除（用于 clearAudited 时清理孤儿工资表）
     */
    @Delete("DELETE FROM wage_record WHERE wage_no = #{wageNo}")
    int deleteByWageNo(@Param("wageNo") String wageNo);

    /**
     * 按工资单号查询（现在允许多条，返回列表，调用方取最新一条即可）
     */
    @Select("SELECT * FROM wage_record WHERE wage_no = #{wageNo} AND deleted = 0 ORDER BY id DESC")
    List<WageRecord> selectListByWageNo(@Param("wageNo") String wageNo);

    /**
     * 兼容旧接口：按工资单号查单条（取最新 id）
     */
    default WageRecord selectByWageNo(String wageNo) {
        List<WageRecord> list = selectListByWageNo(wageNo);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    /**
     * 按 月份 + 工号 查询所有工资记录（用于生成新批次号时判断已有多少条）
     */
    @Select("SELECT * FROM wage_record WHERE settle_period = #{month} AND staff_no = #{staffNo} AND deleted = 0 ORDER BY id ASC")
    List<WageRecord> selectListByMonthAndStaff(@Param("month") String month, @Param("staffNo") String staffNo);
}
