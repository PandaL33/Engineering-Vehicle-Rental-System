package hk.evr.infra.mapper;

import hk.evr.common.scope.NoDataScope;
import hk.evr.infra.db.entity.UserPermissionRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/**
 * 用户-角色关联与权限聚合查询。
 *
 * <p>用于构建"本人"的权限上下文（登录链路）与角色分配，均按 user_id 精确定位，
 * 不存在跨用户遍历，故显式豁免数据范围；接口层写操作由 {@code org:manage} 把关。
 */
@Mapper
@NoDataScope("按 user_id 精确读写关联表，数据隔离由 app_user / role 承担")
public interface UserRoleMapper {

    List<UUID> selectRoleIdsByUser(@Param("userId") UUID userId);

    List<String> selectRoleCodesByUser(@Param("userId") UUID userId);

    List<UserPermissionRow> selectPermissionsByUser(@Param("userId") UUID userId);

    int deleteByUser(@Param("userId") UUID userId);

    int insertUserRole(@Param("userId") UUID userId, @Param("roleId") UUID roleId,
                       @Param("createdBy") UUID createdBy);

    long countByRole(@Param("roleId") UUID roleId);
}
