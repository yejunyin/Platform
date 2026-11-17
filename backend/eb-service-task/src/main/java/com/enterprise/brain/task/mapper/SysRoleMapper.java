package com.enterprise.brain.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.enterprise.brain.task.entity.SysRole;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 角色 Mapper
 */
@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    /**
     * 查询所有角色（按 role_key 排序）
     */
    @Select("SELECT * FROM sys_role ORDER BY role_key")
    List<SysRole> selectAll();

    /**
     * 检查 sys_user 中是否存在使用该角色的用户
     */
    @Select("SELECT COUNT(*) FROM sys_user WHERE role = #{roleKey} AND deleted = 0")
    int countUsersByRole(@Param("roleKey") String roleKey);
}
