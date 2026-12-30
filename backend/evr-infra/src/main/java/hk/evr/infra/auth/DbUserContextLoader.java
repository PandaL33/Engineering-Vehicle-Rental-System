package hk.evr.infra.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.common.auth.UserContextLoader;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeType;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.UserPermissionRow;
import hk.evr.infra.db.entity.UserRow;
import hk.evr.infra.mapper.DepartmentMapper;
import hk.evr.infra.mapper.UserMapper;
import hk.evr.infra.mapper.UserRoleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 由 JWT 的 userId 还原 {@link ScopeContext}：读 app_user / user_role / role_permission。
 *
 * <p>M1 阶段每请求查库（3 条索引查询）；后续里程碑若成为瓶颈，可在 Redis 里按
 * {@code userId + role_permission.version} 缓存，语义不变。
 */
@Component
public class DbUserContextLoader implements UserContextLoader {

    private static final Logger log = LoggerFactory.getLogger(DbUserContextLoader.class);

    private final UserMapper userMapper;
    private final DepartmentMapper departmentMapper;
    private final UserRoleMapper userRoleMapper;
    private final ObjectMapper objectMapper;

    public DbUserContextLoader(UserMapper userMapper, DepartmentMapper departmentMapper,
                               UserRoleMapper userRoleMapper, ObjectMapper objectMapper) {
        this.userMapper = userMapper;
        this.departmentMapper = departmentMapper;
        this.userRoleMapper = userRoleMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public ScopeContext load(String userId) {
        UUID id;
        try {
            id = UUID.fromString(userId);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.SEC_TOKEN_INVALID);
        }
        UserRow user = userMapper.selectRawById(id);
        if (user == null) {
            throw new BizException(ErrorCode.SEC_UNAUTHENTICATED);
        }
        if ("DISABLED".equals(user.getStatus())) {
            throw new BizException(ErrorCode.SEC_ACCOUNT_DISABLED);
        }
        if ("LOCKED".equals(user.getStatus())
                || (user.getLockedUntil() != null && user.getLockedUntil().isAfter(OffsetDateTime.now()))) {
            throw new BizException(ErrorCode.SEC_ACCOUNT_LOCKED);
        }
        DepartmentRow dept = departmentMapper.selectRawById(user.getDeptId());
        if (dept == null) {
            throw new BizException(ErrorCode.SEC_UNAUTHENTICATED, "帳號所屬部門不存在");
        }

        ScopeContext.Builder builder = ScopeContext.builder(user.getId(), user.getDeptId(), dept.getCode(),
                        UserLevel.fromDb(user.getLevel()))
                .userName(user.getName())
                .operatorId(user.getOperatorId())
                .external(Boolean.TRUE.equals(user.getIsExternal()));

        Set<String> roleCodes = new HashSet<>(userRoleMapper.selectRoleCodesByUser(user.getId()));
        builder.roles(roleCodes);

        List<UserPermissionRow> permissions = userRoleMapper.selectPermissionsByUser(user.getId());
        for (UserPermissionRow permission : permissions) {
            ScopeType scope = ScopeType.fromDb(permission.getScope());
            if (scope == null) {
                log.warn("忽略非法 scope 配置 perm={} scope={} user={}", permission.getPermCode(),
                        permission.getScope(), user.getId());
                continue;
            }
            builder.permission(permission.getPermCode(), scope);
            builder.fieldPolicy(permission.getPermCode(), parsePolicy(permission.getFieldPolicy()));
        }
        return builder.build();
    }

    private Map<String, String> parsePolicy(String json) {
        if (json == null || json.isBlank() || "{}".equals(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
        } catch (Exception e) {
            log.warn("field_policy 解析失敗，按空策略處理: {}", json);
            return Map.of();
        }
    }
}
