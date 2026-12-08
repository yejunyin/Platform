package com.enterprise.brain.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.enterprise.brain.task.entity.DbMaterialCallOption;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 补退料运行时配置 Mapper
 */
@Mapper
public interface DbMaterialCallOptionMapper extends BaseMapper<DbMaterialCallOption> {

    @Select("select * from DB_MATERIAL_CALL_OPTION where OPTION_KEY = #{key}")
    DbMaterialCallOption selectByKey(@Param("key") String key);
}
