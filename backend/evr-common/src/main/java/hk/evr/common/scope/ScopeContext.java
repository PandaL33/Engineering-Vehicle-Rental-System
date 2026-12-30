package hk.evr.common.scope;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 一次请求的权限上下文（方案 §5.1「功能权限码 + 数据范围」双维度）。
 *
 * <p>不可变对象：每次请求由 {@code UserContextLoader} 重建，避免跨请求串味。
 */
public final class ScopeContext {

    private final UUID userId;
    private final UUID deptId;
    private final String deptCode;
    private final String userName;
    private final UserLevel level;
    private final UUID operatorId;
    private final boolean external;
    private final Set<String> roleCodes;
    private final Map<String, ScopeType> permScopes;
    private final Map<String, Map<String, String>> fieldPolicies;

    private ScopeContext(Builder b) {
        this.userId = b.userId;
        this.deptId = b.deptId;
        this.deptCode = b.deptCode;
        this.userName = b.userName;
        this.level = b.level == null ? UserLevel.MEMBER : b.level;
        this.operatorId = b.operatorId;
        this.external = b.external;
        this.roleCodes = Collections.unmodifiableSet(new HashSet<>(b.roleCodes));
        this.permScopes = Collections.unmodifiableMap(new HashMap<>(b.permScopes));
        Map<String, Map<String, String>> fp = new HashMap<>();
        b.fieldPolicies.forEach((k, v) -> fp.put(k, Collections.unmodifiableMap(new HashMap<>(v))));
        this.fieldPolicies = Collections.unmodifiableMap(fp);
    }

    public static Builder builder(UUID userId, UUID deptId, String deptCode, UserLevel level) {
        return new Builder(userId, deptId, deptCode, level);
    }

    public UUID userId() {
        return userId;
    }

    public UUID deptId() {
        return deptId;
    }

    public String deptCode() {
        return deptCode;
    }

    public String userName() {
        return userName;
    }

    public UserLevel level() {
        return level;
    }

    public UUID operatorId() {
        return operatorId;
    }

    public boolean isExternal() {
        return external;
    }

    public Set<String> roleCodes() {
        return roleCodes;
    }

    public Map<String, ScopeType> permScopes() {
        return permScopes;
    }

    public Map<String, Map<String, String>> fieldPolicies() {
        return fieldPolicies;
    }

    public boolean isAdmin() {
        return level == UserLevel.ADMIN;
    }

    public boolean isDeptHead() {
        return level == UserLevel.DEPT_HEAD || level == UserLevel.ADMIN;
    }

    /** 移动端轻账号（方案 5.3④）：OPS 部门 + FIELD_WORKER 角色。 */
    public boolean isFieldWorker() {
        return roleCodes.contains("FIELD_WORKER");
    }

    public boolean hasPermission(String permCode) {
        return permScopes.containsKey(permCode);
    }

    /**
     * 解析某资源在某权限码下的数据范围。
     *
     * <p>fail-closed：无该权限码 → 403；{@code SELF_OPERATOR} 但未绑定 operator →
     * 403 {@code SEC_NO_OPERATOR_BINDING}（B-01，绝不降级为部门范围）。
     */
    public ScopeType scopeOf(Resource resource, String permCode) {
        if (isAdmin()) {
            return ScopeType.ALL;
        }
        ScopeType scope = permScopes.get(permCode);
        if (scope == null) {
            throw new BizException(ErrorCode.SEC_NO_PERMISSION, "缺少權限碼 " + permCode);
        }
        if (scope == ScopeType.SELF_OPERATOR && operatorId == null) {
            throw new BizException(ErrorCode.SEC_NO_OPERATOR_BINDING);
        }
        return scope;
    }

    public static final class Builder {
        private final UUID userId;
        private final UUID deptId;
        private final String deptCode;
        private final UserLevel level;
        private String userName;
        private UUID operatorId;
        private boolean external;
        private final Set<String> roleCodes = new HashSet<>();
        private final Map<String, ScopeType> permScopes = new HashMap<>();
        private final Map<String, Map<String, String>> fieldPolicies = new HashMap<>();

        private Builder(UUID userId, UUID deptId, String deptCode, UserLevel level) {
            this.userId = userId;
            this.deptId = deptId;
            this.deptCode = deptCode;
            this.level = level;
        }

        public Builder userName(String userName) {
            this.userName = userName;
            return this;
        }

        public Builder operatorId(UUID operatorId) {
            this.operatorId = operatorId;
            return this;
        }

        public Builder external(boolean external) {
            this.external = external;
            return this;
        }

        public Builder roles(Set<String> roleCodes) {
            this.roleCodes.clear();
            if (roleCodes != null) {
                this.roleCodes.addAll(roleCodes);
            }
            return this;
        }

        public Builder permission(String permCode, ScopeType scope) {
            // 一人多角色：同权限码取最宽范围（rank 最大者）
            ScopeType existing = permScopes.get(permCode);
            if (existing == null || scope.rank() > existing.rank()) {
                permScopes.put(permCode, scope);
            }
            return this;
        }

        public Builder fieldPolicy(String permCode, Map<String, String> policy) {
            fieldPolicies.put(permCode, policy == null ? Collections.emptyMap() : policy);
            return this;
        }

        public ScopeContext build() {
            return new ScopeContext(this);
        }
    }
}
