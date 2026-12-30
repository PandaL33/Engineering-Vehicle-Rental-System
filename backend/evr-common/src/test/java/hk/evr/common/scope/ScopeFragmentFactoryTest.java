package hk.evr.common.scope;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 六种数据范围的片段生成：正反成对断言（方案 §12「每个组合正向 1 条 + 反向 1 条」）。 */
class ScopeFragmentFactoryTest {

    private static final UUID USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID DEPT_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID OPERATOR_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private final ScopeFragmentFactory factory = new ScopeFragmentFactory();

    private ScopeValues values() {
        return new ScopeValues(USER_ID, DEPT_ID, "OPS", OPERATOR_ID);
    }

    @Test
    void allScopeProducesNoPredicate() {
        ScopeFragment fragment = factory.of(Resource.ORDER, "rental_order", ScopeType.ALL, values());
        assertThat(fragment.isAlwaysTrue()).isTrue();
        assertThat(fragment.params()).isEmpty();
    }

    @Test
    void deptScopePositiveAndNegative() {
        ScopeFragment user = factory.of(Resource.USER, "app_user", ScopeType.DEPT, values());
        assertThat(user.sql()).isEqualTo("app_user.dept_id = ?");
        assertThat(user.params()).containsExactly(Map.entry("deptId", DEPT_ID));

        ScopeFragment order = factory.of(Resource.ORDER, "rental_order", ScopeType.DEPT, values());
        assertThat(order.sql()).isEqualTo("rental_order.dept_id = ?");

        ScopeFragment worksheet = factory.of(Resource.WORKSHEET, "worksheet", ScopeType.DEPT, values());
        assertThat(worksheet.sql()).contains("owner_dept_id");
    }

    @Test
    void selfCreatedUsesUserIdOnly() {
        ScopeFragment fragment = factory.of(Resource.INVOICE, "invoice", ScopeType.SELF_CREATED, values());
        assertThat(fragment.sql()).isEqualTo("invoice.created_by = ?");
        assertThat(fragment.params()).containsEntry("userId", USER_ID);
    }

    @Test
    void selfOperatorRequiresAssignmentJoin() {
        ScopeFragment order = factory.of(Resource.ORDER, "rental_order", ScopeType.SELF_OPERATOR, values());
        assertThat(order.sql()).contains("assignment a", "assignment_hose_worker h");
        assertThat(order.params()).hasSize(2);

        ScopeFragment worksheet = factory.of(Resource.WORKSHEET, "worksheet", ScopeType.SELF_OPERATOR, values());
        assertThat(worksheet.sql()).contains("a.id = worksheet.assignment_id");

        ScopeFragment attachment = factory.of(Resource.ATTACHMENT, "attachment", ScopeType.SELF_OPERATOR, values());
        assertThat(attachment.sql()).isEqualTo("attachment.uploaded_by = ?");
    }

    @Test
    void deptCustomerGoesThroughCustomerDept() {
        ScopeFragment invoice = factory.of(Resource.INVOICE, "invoice", ScopeType.DEPT_CUSTOMER, values());
        assertThat(invoice.sql()).contains("customer c", "c.dept_id = ?");

        ScopeFragment payment = factory.of(Resource.PAYMENT, "payment", ScopeType.DEPT_CUSTOMER, values());
        assertThat(payment.sql()).contains("payment.customer_id");
    }

    @Test
    void downstreamOnlyAppliesToOrders() {
        ScopeFragment order = factory.of(Resource.ORDER, "rental_order", ScopeType.DEPT_DOWNSTREAM, values());
        assertThat(order.sql()).contains("department_task t", "t.dept_code = ?");

        ScopeFragment invoice = factory.of(Resource.INVOICE, "invoice", ScopeType.DEPT_DOWNSTREAM, values());
        assertThat(invoice.isAlwaysFalse()).isTrue();
    }

    /** 反例：未定义组合必须拒绝，而不是"悄悄放行全部"（fail-closed）。 */
    @Test
    void undefinedCombinationIsDenied() {
        assertThat(factory.of(Resource.DEPARTMENT, "department", ScopeType.SELF_OPERATOR, values()).isAlwaysFalse())
                .isTrue();
        assertThat(factory.of(Resource.ROLE, "role", ScopeType.SELF_OPERATOR, values()).isAlwaysFalse()).isTrue();
        assertThat(factory.of(Resource.USER, "app_user", ScopeType.DEPT_DOWNSTREAM, values()).isAlwaysFalse())
                .isTrue();
    }

    @Test
    void fieldWorkerWithoutOperatorBindingIsDenied() {
        ScopeContext ctx = ScopeContext.builder(USER_ID, DEPT_ID, "OPS", UserLevel.MEMBER)
                .roles(Set.of("FIELD_WORKER"))
                .permission("worksheet:submit", ScopeType.SELF_OPERATOR)
                .build();
        ScopeSpec spec = new ScopeSpec("x", Resource.WORKSHEET, "worksheet:submit", "", false);

        assertThatThrownBy(() -> factory.build(spec, ctx))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(ErrorCode.SEC_NO_OPERATOR_BINDING));
    }

    @Test
    void missingPermissionIsDenied() {
        ScopeContext ctx = ScopeContext.builder(USER_ID, DEPT_ID, "SALES", UserLevel.MEMBER).build();
        ScopeSpec spec = new ScopeSpec("x", Resource.USER, "org:manage", "", false);
        assertThatThrownBy(() -> factory.build(spec, ctx))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(ErrorCode.SEC_NO_PERMISSION));
    }

    /** declaredRefs 必须覆盖每个分支用到的列，SchemaGuard 才不会漏检。 */
    @Test
    void declaredRefsCoverEveryScopeBranch() {
        assertThat(factory.declaredRefs(Resource.WORKSHEET)).contains(
                new ColumnRef("worksheet", "owner_dept_id"),
                new ColumnRef("worksheet", "created_by"),
                new ColumnRef("worksheet", "assignment_id"),
                new ColumnRef("assignment", "operator_id"),
                new ColumnRef("assignment_hose_worker", "worker_operator_id"));
        assertThat(factory.declaredRefs(Resource.USER))
                .contains(new ColumnRef("app_user", "dept_id"), new ColumnRef("app_user", "id"));
    }
}
