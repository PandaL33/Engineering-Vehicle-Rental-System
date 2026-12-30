package hk.evr.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.RoleRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** 角色 Mapper。 */
@org.apache.ibatis.annotations.Mapper
@DataScope(resource = Resource.ROLE, perm = PermCode.ORG_READ)
public interface RoleMapper extends BaseMapper<RoleRow> {

    @DataScope(resource = Resource.ROLE, perm = PermCode.ORG_READ, alias = "r")
    List<RoleRow> searchRoles(@Param("deptCode") String deptCode);

    @NoDataScope("ScopedRepository 写路径判定：先取原始行，再按 scope 决定 403 或 409")
    RoleRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.ROLE, perm = PermCode.ORG_MANAGE)
    int updateRole(@Param("r") RoleRow row);
}
