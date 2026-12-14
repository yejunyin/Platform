package com.enterprise.brain.task.boxinbound.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.enterprise.brain.task.boxinbound.entity.MesBoxInboundDetail;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface MesBoxInboundDetailMapper extends BaseMapper<MesBoxInboundDetail> {

    /**
     * 解绑料箱编码：原生 SQL 显式 SET NULL，
     * 绕过 MyBatis-Plus NOT_NULL 更新策略 + mssql-jdbc 对 null 时间字段的 varbinary 隐式转换
     */
    @Update("UPDATE mes_box_inbound_detail " +
            "SET box_code = NULL, bound_time = NULL, update_time = #{updateTime} " +
            "WHERE id = #{id} AND deleted = 0")
    int unbindBoxCode(@Param("id") Long id, @Param("updateTime") LocalDateTime updateTime);
}
