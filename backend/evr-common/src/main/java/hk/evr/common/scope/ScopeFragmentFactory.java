package hk.evr.common.scope;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * scope 片段工厂（方案 §5.3 的六个分支）。
 *
 * <p>约定：
 * <ul>
 *   <li>片段只含 {@code ?} 占位符与按序绑定的参数，杜绝字符串拼接注入（NC-08）；</li>
 *   <li>限定名 = 语句别名（{@link ScopeSpec#qualifier()}），未起别名时用表名；</li>
 *   <li>未定义的「资源 × 范围」一律 {@code 1 = 0}（fail-closed，不猜）；</li>
 *   <li>每个片段显式声明 {@link ColumnRef}，供 SchemaGuard 校验列名真实存在（NC-02）。</li>
 * </ul>
 */
public final class ScopeFragmentFactory {

    /** 生产入口：按上下文解析范围并产出片段。 */
    public ScopeFragment build(ScopeSpec spec, ScopeContext ctx) {
        Resource resource = spec.resource();
        String q = spec.qualifier();
        // 方案 5.3④：移动端轻账号按 operatorId 过滤（仅业务资源；组织资源仍按其声明范围，
        // 否则 /me 之类"看本人档案"的接口会因 undefined 返回 1=0 而永久 403）
        if (ctx.isFieldWorker() && isFieldWorkerResource(resource)) {
            // B-01：移动端轻账号必须绑定機手档案，绝不降级为部门范围（fail-closed）
            if (ctx.operatorId() == null) {
                throw new BizException(ErrorCode.SEC_NO_OPERATOR_BINDING);
            }
            return selfOperator(resource, q, ScopeValues.of(ctx));
        }
        ScopeType scope = ctx.scopeOf(resource, spec.perm());
        return of(resource, q, scope, ScopeValues.of(ctx));
    }

    public ScopeFragment of(Resource resource, String q, ScopeType scope, ScopeValues v) {
        switch (scope) {
            case ALL:
                return ScopeFragment.alwaysTrue();
            case SELF_OPERATOR:
                return selfOperator(resource, q, v);
            case SELF_CREATED:
                return selfCreated(resource, q, v);
            case DEPT_CUSTOMER:
                return deptCustomer(resource, q, v);
            case DEPT_DOWNSTREAM:
                return downstream(resource, q, v);
            case DEPT:
                return dept(resource, q, v);
            default:
                return ScopeFragment.alwaysFalse();
        }
    }

    private boolean isFieldWorkerResource(Resource resource) {
        return resource == Resource.ORDER || resource == Resource.WORKSHEET || resource == Resource.ATTACHMENT
                || resource == Resource.ASSIGNMENT || resource == Resource.ORDER_REQUIREMENT;
    }

    /** SELF_OPERATOR：機手维度，必须经 assignment（NC-02：施工單没有 operator 列）。 */
    private ScopeFragment selfOperator(Resource r, String q, ScopeValues v) {
        switch (r) {
            case ORDER:
                return ScopeFragment.builder("EXISTS (SELECT 1 FROM assignment a WHERE a.order_id = " + q + ".id"
                        + " AND (a.operator_id = ? OR EXISTS (SELECT 1 FROM assignment_hose_worker h"
                        + " WHERE h.assignment_id = a.id AND h.worker_operator_id = ?)))")
                        .param("opId", v.operatorId()).param("opId2", v.operatorId())
                        .ref(r.table(), "id").ref("assignment", "order_id").ref("assignment", "operator_id")
                        .ref("assignment_hose_worker", "assignment_id")
                        .ref("assignment_hose_worker", "worker_operator_id")
                        .build();
            case WORKSHEET:
                return ScopeFragment.builder("EXISTS (SELECT 1 FROM assignment a WHERE a.id = " + q + ".assignment_id"
                        + " AND (a.operator_id = ? OR EXISTS (SELECT 1 FROM assignment_hose_worker h"
                        + " WHERE h.assignment_id = a.id AND h.worker_operator_id = ?)))")
                        .param("opId", v.operatorId()).param("opId2", v.operatorId())
                        .ref(r.table(), "assignment_id").ref("assignment", "id").ref("assignment", "operator_id")
                        .ref("assignment_hose_worker", "assignment_id")
                        .ref("assignment_hose_worker", "worker_operator_id")
                        .build();
            case ASSIGNMENT:
                return ScopeFragment.builder(q + ".operator_id = ?")
                        .param("opId", v.operatorId())
                        .ref(r.table(), "operator_id")
                        .build();
            case ORDER_REQUIREMENT:
                return ScopeFragment.builder("EXISTS (SELECT 1 FROM assignment a WHERE a.requirement_id = " + q + ".id"
                        + " AND (a.operator_id = ? OR EXISTS (SELECT 1 FROM assignment_hose_worker h"
                        + " WHERE h.assignment_id = a.id AND h.worker_operator_id = ?)))")
                        .param("opId", v.operatorId()).param("opId2", v.operatorId())
                        .ref(r.table(), "id").ref("assignment", "requirement_id").ref("assignment", "operator_id")
                        .ref("assignment_hose_worker", "assignment_id")
                        .ref("assignment_hose_worker", "worker_operator_id")
                        .build();
            case ATTACHMENT:
                return ScopeFragment.builder(q + ".uploaded_by = ?")
                        .param("userId", v.userId())
                        .ref(r.table(), "uploaded_by")
                        .build();
            default:
                return ScopeFragment.alwaysFalse();
        }
    }

    /** SELF_CREATED：创建人维度（不依赖 operatorId）。 */
    private ScopeFragment selfCreated(Resource r, String q, ScopeValues v) {
        switch (r) {
            case ORDER:
            case QUOTATION:
            case FINANCE_SALES_ORDER:
            case WORKSHEET:
            case INVOICE:
            case PAYMENT:
            case CUSTOMER:
            case SITE:
                return ScopeFragment.builder(q + ".created_by = ?")
                        .param("userId", v.userId())
                        .ref(r.table(), "created_by")
                        .build();
            case USER:
                // M1：本人档案
                return ScopeFragment.builder(q + ".id = ?")
                        .param("userId", v.userId())
                        .ref(r.table(), "id")
                        .build();
            default:
                return ScopeFragment.alwaysFalse();
        }
    }

    /** DEPT_CUSTOMER：通过客户归属可达（customer 表只有 dept_id，NC-02）。 */
    private ScopeFragment deptCustomer(Resource r, String q, ScopeValues v) {
        switch (r) {
            case INVOICE:
                return ScopeFragment.builder("EXISTS (SELECT 1 FROM rental_order o2 JOIN customer c"
                        + " ON c.id = o2.customer_id WHERE o2.id = " + q + ".order_id AND c.dept_id = ?)")
                        .param("dept", v.deptId())
                        .ref(r.table(), "order_id").ref("rental_order", "id")
                        .ref("rental_order", "customer_id").ref("customer", "id").ref("customer", "dept_id")
                        .build();
            case PAYMENT:
                return ScopeFragment.builder("EXISTS (SELECT 1 FROM customer c WHERE c.id = " + q
                        + ".customer_id AND c.dept_id = ?)")
                        .param("dept", v.deptId())
                        .ref(r.table(), "customer_id").ref("customer", "id").ref("customer", "dept_id")
                        .build();
            default:
                return ScopeFragment.alwaysFalse();
        }
    }

    /** DEPT_DOWNSTREAM：纯任务驱动（NB-01），对订单及其需求行成立。 */
    private ScopeFragment downstream(Resource r, String q, ScopeValues v) {
        if (r == Resource.ORDER) {
            return ScopeFragment.builder("EXISTS (SELECT 1 FROM department_task t WHERE t.order_id = " + q + ".id"
                    + " AND t.dept_code = ? AND t.status IN ('PENDING','CONFIRMED','REJECTED'))"
                    + " AND " + q + ".status IN ('DISPATCHED','READY','IN_PROGRESS','WS_SUBMITTED','WS_APPROVED',"
                    + "'QUOTE_DONE','SO_DONE','INVOICE_ISSUED','AR_SENT','PARTIAL_PAID','CLOSED','TERMINATED','ON_HOLD')")
                    .param("dept", v.deptCode())
                    .ref(r.table(), "id").ref(r.table(), "status")
                    .ref("department_task", "order_id").ref("department_task", "dept_code")
                    .ref("department_task", "status")
                    .build();
        }
        if (r == Resource.ORDER_REQUIREMENT) {
            return ScopeFragment.builder("EXISTS (SELECT 1 FROM rental_order o JOIN department_task t"
                    + " ON t.order_id = o.id WHERE o.id = " + q + ".order_id AND t.dept_code = ?"
                    + " AND t.status IN ('PENDING','CONFIRMED','REJECTED')"
                    + " AND o.status IN ('DISPATCHED','READY','IN_PROGRESS','WS_SUBMITTED','WS_APPROVED',"
                    + "'QUOTE_DONE','SO_DONE','INVOICE_ISSUED','AR_SENT','PARTIAL_PAID','CLOSED','TERMINATED','ON_HOLD'))")
                    .param("dept", v.deptCode())
                    .ref(r.table(), "order_id").ref("rental_order", "id").ref("rental_order", "status")
                    .ref("department_task", "order_id").ref("department_task", "dept_code")
                    .ref("department_task", "status")
                    .build();
        }
        return ScopeFragment.alwaysFalse();
    }

    /** DEPT：本部门（dept_id / owner_dept_id 命中，方案 §5.1）。 */
    private ScopeFragment dept(Resource r, String q, ScopeValues v) {
        switch (r) {
            case USER:
                return deptColumn(r, q, "dept_id", v);
            case DEPARTMENT:
                return ScopeFragment.builder(q + ".id = ?")
                        .param("deptId", v.deptId())
                        .ref(r.table(), "id")
                        .build();
            case ROLE:
                return ScopeFragment.builder("(" + q + ".dept_code IS NULL OR " + q + ".dept_code = ?)")
                        .param("deptCode", v.deptCode())
                        .ref(r.table(), "dept_code")
                        .build();
            case DICT_ITEM:
                // 全局字典无部门列：对全部已登入用户可读（不涉及业务数据隔离）
                return ScopeFragment.alwaysTrue();
            case ORDER:
                // 既有口径（M0/M1 已固化）：DEPT 仅按创建部门 dept_id 命中，owner_dept_id 不下沉到片段，
                // 以免改变已验收的 M1 语义；Operation 的跨部门可见性通过 ALL 授权解决（见 V4 种子）。
                return deptColumn(r, q, "dept_id", v);
            case ORDER_REQUIREMENT:
                return ScopeFragment.builder("EXISTS (SELECT 1 FROM rental_order o WHERE o.id = " + q + ".order_id"
                        + " AND o.dept_id = ?)")
                        .param("deptId", v.deptId())
                        .ref(r.table(), "order_id").ref("rental_order", "id")
                        .ref("rental_order", "dept_id")
                        .build();
            case PAYMENT:
            case CUSTOMER:
            case SITE:
            case PUMP:
            case OPERATOR:
            case ASSIGNMENT:
            case MAINTENANCE_ORDER:
                return deptColumn(r, q, "dept_id", v);
            case DEPARTMENT_TASK:
                return deptColumn(r, q, "owner_dept_id", v);
            case WORKSHEET:
            case INVOICE:
            case QUOTATION:
            case FINANCE_SALES_ORDER:
            case ATTACHMENT:
                return deptColumn(r, q, "owner_dept_id", v);
            default:
                return ScopeFragment.alwaysFalse();
        }
    }

    private ScopeFragment deptColumn(Resource r, String q, String column, ScopeValues v) {
        return ScopeFragment.builder(q + "." + column + " = ?")
                .param("deptId", v.deptId())
                .ref(r.table(), column)
                .build();
    }

    /**
     * 某资源在全部范围下声明的列（供 SchemaGuard 校验）。
     *
     * <p>该资源所有可能生成的片段都会被覆盖，避免"某个 scope 分支引用了不存在的列"逃过启动自检。
     */
    public List<ColumnRef> declaredRefs(Resource resource) {
        Set<ColumnRef> refs = new LinkedHashSet<>();
        for (ScopeType scope : ScopeType.values()) {
            ScopeFragment f = of(resource, resource.table(), scope, ScopeValues.dummy());
            refs.addAll(f.declaredRefs());
        }
        return new ArrayList<>(refs);
    }
}
