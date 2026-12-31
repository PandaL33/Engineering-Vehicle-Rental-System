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

    /** 審批人解析（T-09）：按部門 + 層級找現職負責人，屬系統行為，不按數據範圍過濾。 */
    @NoDataScope("審批人解析是系統行為，按部門與層級取現職負責人")
    @org.apache.ibatis.annotations.Select("SELECT u.id FROM app_user u WHERE u.dept_id = #{deptId}"
            + " AND u.level = #{level} AND u.status = 'ACTIVE' ORDER BY u.created_at LIMIT 1")
    UUID findActiveByDeptAndLevel(@Param("deptId") UUID deptId, @Param("level") String level);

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
