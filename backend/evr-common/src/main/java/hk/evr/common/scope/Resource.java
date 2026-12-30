package hk.evr.common.scope;

/**
 * 资源类型（方案 §5.3 Aliases.of(r)）：决定 scope 片段引用的表名与占位符。
 *
 * <p>M0/M1 阶段实际登记的是组织类资源（USER/DEPARTMENT/ROLE）；业务资源在此一并声明，
 * 片段（{@link ScopeFragmentFactory}）与单元测试按同一份定义覆盖 6 scope × 5 资源矩阵，
 * 待 M2 起业务表迁移落地后由 SchemaGuard 自动纳入列名校验（见 {@link ScopeFragmentFactory#declaredRefs}）。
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
