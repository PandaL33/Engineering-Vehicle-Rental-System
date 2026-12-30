package hk.evr.common.scope;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 上下文语义：多角色取最宽范围、无权限码 fail-closed、SELF_OPERATOR 未绑定 operator 直接 403。 */
class ScopeContextTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID DEPT = UUID.randomUUID();

    @Test
    void widestScopeWinsAcrossRoles() {
        ScopeContext ctx = ScopeContext.builder(USER, DEPT, "OPS", UserLevel.MEMBER)
                .permission("order:read", ScopeType.SELF_CREATED)
                .permission("order:read", ScopeType.DEPT)
                .build();
        assertThat(ctx.scopeOf(Resource.ORDER, "order:read")).isEqualTo(ScopeType.DEPT);
    }

    @Test
    void missingPermissionIsDenied() {
        ScopeContext ctx = ScopeContext.builder(USER, DEPT, "OPS", UserLevel.MEMBER).build();
        assertThatThrownBy(() -> ctx.scopeOf(Resource.ORDER, "order:read"))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(ErrorCode.SEC_NO_PERMISSION));
    }

    @Test
    void selfOperatorWithoutBindingIsDenied() {
        ScopeContext ctx = ScopeContext.builder(USER, DEPT, "OPS", UserLevel.MEMBER)
                .roles(Set.of("FIELD_WORKER"))
                .permission("worksheet:submit", ScopeType.SELF_OPERATOR)
                .build();
        assertThatThrownBy(() -> ctx.scopeOf(Resource.WORKSHEET, "worksheet:submit"))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode())
                        .isEqualTo(ErrorCode.SEC_NO_OPERATOR_BINDING));
    }

    @Test
    void adminAlwaysGetsAll() {
        ScopeContext ctx = ScopeContext.builder(USER, DEPT, "MGMT", UserLevel.ADMIN).build();
        assertThat(ctx.scopeOf(Resource.ORDER, "order:read")).isEqualTo(ScopeType.ALL);
        assertThat(ctx.isDeptHead()).isTrue();
    }
}
