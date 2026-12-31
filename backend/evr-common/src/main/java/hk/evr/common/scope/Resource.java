package hk.evr.common.scope;

/**
 * 资源类型（方案 §5.3 Aliases.of(r)）：决定 scope 片段引用的表名与占位符。
 *
 * <p>M0/M1 阶段登记组织类资源；M2 起补客户/地盤/订单/需求行/派工/泵車/機手/部门任务等业务资源，
 * 片段（{@link ScopeFragmentFactory}）与单元测试按同一份定义覆盖 scope × 资源矩阵，
 * SchemaGuard 会校验所有被引用列在真实库中存在（见 {@link ScopeFragmentFactory#declaredRefs}）。
 */
public enum Resource {

    // ---- 业务资源（方案 §5.3 明确给出片段） ----
    ORDER("rental_order"),
    WORKSHEET("worksheet"),
    INVOICE("invoice"),
    PAYMENT("payment"),
    QUOTATION("quotation"),
    FINANCE_SALES_ORDER("finance_sales_order"),
    ATTACHMENT("attachment"),

    // ---- M2 业务资源 ----
    CUSTOMER("customer"),
    SITE("site"),
    ORDER_REQUIREMENT("order_requirement"),
    ASSIGNMENT("assignment"),
    PUMP("pump"),
    OPERATOR("operator"),
    MAINTENANCE_ORDER("maintenance_order"),
    DEPARTMENT_TASK("department_task"),
    SHORTAGE_ALERT("shortage_alert"),

    // ---- 组织资源（M1 新增，沿用同一套 scope 语义） ----
    DEPARTMENT("department"),
    USER("app_user"),
    ROLE("role"),
    DICT_ITEM("dict_item");

    private final String table;

    Resource(String table) {
        this.table = table;
    }

    public String table() {
        return table;
    }
}
