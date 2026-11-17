package com.enterprise.brain.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.enterprise.brain.task.entity.SysRolePermission;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 角色-大目录权限 Mapper
 */
@Mapper
public interface SysRolePermissionMapper extends BaseMapper<SysRolePermission> {

    /** 查询指定角色的所有大目录权限 */
    @Select("SELECT domain_key FROM sys_role_permission WHERE role_key = #{roleKey} ORDER BY domain_key")
    List<String> selectDomainsByRole(@Param("roleKey") String roleKey);

    /** 查询所有唯一角色 */
    @Select("SELECT DISTINCT role_key FROM sys_role_permission ORDER BY role_key")
    List<String> selectAllRoles();
}
