package hk.evr.infra.db.entity;

import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeType;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 行级可见性：同一行的正例与反例成对断言（方案 §12 NI-17）。 */
class ScopeVisibleTest {

    private static final UUID DEPT_A = UUID.randomUUID();
    private static final UUID DEPT_B = UUID.randomUUID();
    private static final UUID ME = UUID.randomUUID();

    private final ScopeContext member = ScopeContext.builder(ME, DEPT_A, "SALES", UserLevel.MEMBER)
            .roles(Set.of("SALES_MEMBER"))
            .permission("org:read", ScopeType.DEPT)
            .build();

    @Test
    void userInSameDeptVisibleButOtherDeptNot() {
        UserRow mine = user(ME, DEPT_A);
        UserRow colleague = user(UUID.randomUUID(), DEPT_A);
        UserRow outsider = user(UUID.randomUUID(), DEPT_B);

        assertThat(mine.visibleTo(member, ScopeType.DEPT)).isTrue();
        assertThat(colleague.visibleTo(member, ScopeType.DEPT)).isTrue();
        assertThat(outsider.visibleTo(member, ScopeType.DEPT)).isFalse();
    }

    @Test
    void selfScopedUserOnlySeesOwnRow() {
        assertThat(user(ME, DEPT_A).visibleTo(member, ScopeType.SELF_CREATED)).isTrue();
        assertThat(user(UUID.randomUUID(), DEPT_A).visibleTo(member, ScopeType.SELF_CREATED)).isFalse();
    }

    @Test
    void departmentVisibleByOwnDeptId() {
        DepartmentRow own = department(DEPT_A);
        DepartmentRow other = department(DEPT_B);
        assertThat(own.visibleTo(member, ScopeType.DEPT)).isTrue();
        assertThat(other.visibleTo(member, ScopeType.DEPT)).isFalse();
        assertThat(other.visibleTo(member, ScopeType.ALL)).isTrue();
    }

    @Test
    void genericRoleVisibleToAllDeptsButDeptRoleLimited() {
        RoleRow generic = role(null);
        RoleRow salesRole = role("SALES");
        RoleRow opsRole = role("OPS");
        assertThat(generic.visibleTo(member, ScopeType.DEPT)).isTrue();
        assertThat(salesRole.visibleTo(member, ScopeType.DEPT)).isTrue();
        assertThat(opsRole.visibleTo(member, ScopeType.DEPT)).isFalse();
    }

    @Test
    void unsupportedScopeIsDeniedByDefault() {
        assertThat(user(ME, DEPT_A).visibleTo(member, ScopeType.DEPT_DOWNSTREAM)).isFalse();
    }

    private UserRow user(UUID id, UUID deptId) {
        UserRow row = new UserRow();
        row.setId(id);
        row.setDeptId(deptId);
        return row;
    }

    private DepartmentRow department(UUID id) {
        DepartmentRow row = new DepartmentRow();
        row.setId(id);
        return row;
    }

    private RoleRow role(String deptCode) {
        RoleRow row = new RoleRow();
        row.setId(UUID.randomUUID());
        row.setDeptCode(deptCode);
        return row;
    }
}
