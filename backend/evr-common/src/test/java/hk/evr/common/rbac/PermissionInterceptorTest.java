package hk.evr.common.rbac;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 接口层强制点：有码放行、无码 403、未声明 403（fail-closed），并写 DENIED 审计。 */
class PermissionInterceptorTest {

    private final AuditWriter auditWriter = mock(AuditWriter.class);
    private final PermissionInterceptor interceptor =
            new PermissionInterceptor(auditWriter, List.of("/api/v1/auth/login"));
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @BeforeEach
    void setUp() {
        ScopeContextHolder.set(ScopeContext.builder(UUID.randomUUID(), UUID.randomUUID(), "SALES",
                        UserLevel.MEMBER)
                .permission(PermCode.ORG_READ, ScopeType.DEPT)
                .build());
    }

    @AfterEach
    void tearDown() {
        ScopeContextHolder.clear();
    }

    @Test
    void allowsWhenPermissionPresent() throws Exception {
        HandlerMethod handler = new HandlerMethod(new Fixture(), Fixture.class.getMethod("read"));
        assertThat(interceptor.preHandle(request("/api/v1/departments"), response, handler)).isTrue();
    }

    @Test
    void deniesWhenPermissionMissing() throws Exception {
        HandlerMethod handler = new HandlerMethod(new Fixture(), Fixture.class.getMethod("manage"));
        assertThatThrownBy(() -> interceptor.preHandle(request("/api/v1/users"), response, handler))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(ErrorCode.SEC_NO_PERMISSION));
        verify(auditWriter).denied(anyString(), anyString(), anyString());
    }

    @Test
    void deniesUndeclaredRoute() throws Exception {
        HandlerMethod handler = new HandlerMethod(new Fixture(), Fixture.class.getMethod("unguarded"));
        assertThatThrownBy(() -> interceptor.preHandle(request("/api/v1/whatever"), response, handler))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode())
                        .isEqualTo(ErrorCode.SEC_ROUTE_NOT_GUARDED));
    }

    @Test
    void publicPathNeedsNoContext() throws Exception {
        ScopeContextHolder.clear();
        HandlerMethod handler = new HandlerMethod(new Fixture(), Fixture.class.getMethod("unguarded"));
        assertThat(interceptor.preHandle(request("/api/v1/auth/login"), response, handler)).isTrue();
    }

    private MockHttpServletRequest request(String uri) {
        return new MockHttpServletRequest("GET", uri);
    }

    /** 测试夹具：三种声明形态。 */
    static class Fixture {
        @RequirePermission(PermCode.ORG_READ)
        public void read() {
        }

        @RequirePermission(PermCode.ORG_MANAGE)
        public void manage() {
        }

        public void unguarded() {
        }
    }
}
