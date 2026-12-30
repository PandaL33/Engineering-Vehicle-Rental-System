package hk.evr.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.RolePermissionRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * 角色权限 Mapper。
 *
 * <p>该表无部门列：隔离由 role 表承担（见 RoleMapper），此处按 role_id 精确读写；
 * 接口层由 {@code org:manage} 把关。
 */
@org.apache.ibatis.annotations.Mapper
@NoDataScope("角色权限配置表按 role_id 精确读写，数据隔离由 role 表承担")
public interface RolePermissionMapper extends BaseMapper<RolePermissionRow> {

    List<RolePermissionRow> selectByRoleId(@Param("roleId") UUID roleId);

    int deleteByRoleId(@Param("roleId") UUID roleId);

    int insertPermission(@Param("p") RolePermissionRow row);

    long countByRoleId(@Param("roleId") UUID roleId);
}
