package com.enterprise.brain.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.enterprise.brain.task.entity.MesProductOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * MES 生产订单 Mapper（只读，外加 BOMflag 维护）
 */
@Mapper
public interface MesProductOrderMapper extends BaseMapper<MesProductOrder> {

    /**
     * 拉取当天生产订单（注塑车间）；keyword 不为空时按任务号/工单号/产品名搜索且不限时间
     */
    @Select("<script>" +
            "select TOP 500 id,producttype,starttime,ordercode,pcode,machcode,materialid,materialname,total,spec,dept,staffname," +
            "scheduledpriority as schedulepriority,unit,BOMflag " +
            "from mes_dwd_productOrder " +
            "where 1=1 " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "  and (pcode like '%' + #{keyword} + '%' or ordercode like '%' + #{keyword} + '%' or materialname like '%' + #{keyword} + '%')" +
            "</if>" +
            "<if test='keyword == null or keyword == \"\"'>" +
            "  and starttime >= CAST(GETDATE() AS DATE) and starttime &lt; DATEADD(DAY, 1, CAST(GETDATE() AS DATE))" +
            "  and dept='注塑车间'" +
            "</if>" +
            " order by starttime asc" +
            "</script>")
    List<MesProductOrder> selectAllOrders(@Param("keyword") String keyword);

    /**
     * 工资核算同步用：拉取近一年 MES 生产订单（不按车间/当天过滤），按开始时间倒序
     */
    @Select("select TOP 5000 id,producttype,starttime,ordercode,pcode,machcode,materialid,materialname,total,spec,dept,staffname," +
            "scheduledpriority as schedulepriority,unit,BOMflag " +
            "from mes_dwd_productOrder where starttime >= DATEADD(MONTH, -12, GETDATE()) " +
            "order by starttime desc")
    List<MesProductOrder> selectWageSyncList();

    /**
     * 按任务单号 pcode 查询单条订单（含 BOMflag）
     */
    @Select("select TOP 1 id,producttype,starttime,ordercode,pcode,machcode,materialid,materialname,total,spec,dept,staffname," +
            "scheduledpriority as schedulepriority,unit,BOMflag " +
            "from mes_dwd_productOrder " +
            "where pcode = #{pcode} order by id asc")
    MesProductOrder selectByPcode(@Param("pcode") String pcode);

    /**
     * 将指定任务的 BOMflag 置为 1（已同步）
     */
    @Update("update mes_dwd_productOrder set BOMflag = '1' where pcode = #{pcode}")
    int markBomSynced(@Param("pcode") String pcode);
}
