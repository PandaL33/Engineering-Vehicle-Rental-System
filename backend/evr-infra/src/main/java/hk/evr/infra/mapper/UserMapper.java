package hk.evr.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.UserRow;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 用户 Mapper：读走 org:read 范围，写走 org:manage 范围。 */
@org.apache.ibatis.annotations.Mapper
@DataScope(resource = Resource.USER, perm = PermCode.ORG_READ)
public interface UserMapper extends BaseMapper<UserRow> {

    @NoDataScope("登入前按手机号/工号查账号，此时尚无 ScopeContext")
    UserRow selectByLogin(@Param("login") String login);

    @NoDataScope("ScopedRepository 写路径判定：先取原始行，再按 scope 决定 403 或 409")
    UserRow selectRawById(@Param("id") UUID id);

    @DataScope(resource = Resource.USER, perm = PermCode.ORG_READ, alias = "u")
    List<UserRow> searchUsers(@Param("deptId") UUID deptId, @Param("q") String q,
                              @Param("status") String status, @Param("level") String level,
                              @Param("limit") int limit, @Param("offset") int offset);

    @DataScope(resource = Resource.USER, perm = PermCode.ORG_READ, alias = "u")
    long countUsers(@Param("deptId") UUID deptId, @Param("q") String q,
                    @Param("status") String status, @Param("level") String level);

    @DataScope(resource = Resource.USER, perm = PermCode.ORG_MANAGE)
    int updateUser(@Param("u") UserRow row);

    @DataScope(resource = Resource.USER, perm = PermCode.ORG_MANAGE)
    int updatePassword(@Param("id") UUID id, @Param("passwordHash") String passwordHash,
                       @Param("updatedBy") UUID updatedBy);

    @NoDataScope("登入失败计数/锁定：认证链路，与业务数据范围无关")
    int updateLoginState(@Param("id") UUID id, @Param("failedCount") int failedCount,
                         @Param("lockedUntil") OffsetDateTime lockedUntil,
                         @Param("lastLoginAt") OffsetDateTime lastLoginAt);
}
