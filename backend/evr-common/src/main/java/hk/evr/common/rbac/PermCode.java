package hk.evr.common.rbac;

/**
 * 功能权限码（方案 §5.2）。
 *
 * <p>命名口径 {@code 资源:动作}；M0/M1 为组织与审计，M2 起补客户/地盤/订单/派工/泵車/機手/部门任务。
 */
public final class PermCode {

    // ---- M16 权限与组织 ----
    public static final String ORG_READ = "org:read";
    public static final String ORG_MANAGE = "org:manage";

    // ---- M20 审计 ----
    public static final String AUDIT_READ = "audit:read";

    // ---- M1 客户与地盤（方案 §4.2） ----
    public static final String CUSTOMER_READ = "customer:read";
    public static final String CUSTOMER_CREATE = "customer:create";
    public static final String CUSTOMER_UPDATE = "customer:update";
    public static final String SITE_READ = "site:read";
    public static final String SITE_UPDATE = "site:update";
    public static final String SITE_BLACKLIST = "site:blacklist";

    // ---- M2 订单与派工（方案 §4.3 / §4.4） ----
    public static final String ORDER_READ = "order:read";
    public static final String ORDER_CREATE = "order:create";
    public static final String ORDER_UPDATE = "order:update";
    public static final String ORDER_CONFIRM = "order:confirm";
    public static final String ORDER_CANCEL = "order:cancel";
    public static final String DISPATCH_READ = "dispatch:read";
    public static final String DISPATCH_ASSIGN = "dispatch:assign";
    public static final String DISPATCH_APPROVE = "dispatch:approve";
    public static final String PUMP_READ = "pump:read";
    public static final String PUMP_UPDATE = "pump:update";
    public static final String PUMP_STATUS = "pump:status";
    public static final String PUMP_MAINTENANCE = "pump:maintenance";
    public static final String OPERATOR_READ = "operator:read";
    public static final String OPERATOR_UPDATE = "operator:update";
    public static final String TASK_READ = "task:read";
    public static final String TASK_UPDATE = "task:update";
    public static final String TASK_APPROVE = "task:approve";
    public static final String HOSE_ASSIGN = "hose:assign";
    public static final String ALERT_READ = "alert:read";

    // ---- M3 審批（方案 §4.8 / §5.2） ----
    public static final String APPROVAL_READ = "approval:read";
    public static final String APPROVAL_DECIDE = "approval:decide";
    public static final String APPROVAL_RESUME = "approval:resume";

    // ---- M4 施工單 / 報價 / 銷售訂單 / 發票（方案 §3.6 / §3.7 / §7.5） ----
    public static final String WORKSHEET_READ = "worksheet:read";
    public static final String WORKSHEET_CREATE = "worksheet:create";
    public static final String WORKSHEET_UPDATE = "worksheet:update";
    public static final String WORKSHEET_SUBMIT = "worksheet:submit";
    public static final String WORKSHEET_APPROVE = "worksheet:approve";
    public static final String WORKSHEET_REOPEN = "worksheet:reopen";
    public static final String MATERIAL_READ = "material:read";
    public static final String ATTACHMENT_READ = "attachment:read";
    public static final String ATTACHMENT_UPLOAD = "attachment:upload";
    public static final String QUOTATION_READ = "quotation:read";
    public static final String QUOTATION_CREATE = "quotation:create";
    public static final String QUOTATION_UPDATE = "quotation:update";
    public static final String QUOTATION_APPROVE = "quotation:approve";
    public static final String FIN_SO_READ = "finso:read";
    public static final String FIN_SO_CREATE = "finso:create";
    public static final String FIN_SO_APPROVE = "finso:approve";
    public static final String INVOICE_READ = "invoice:read";
    public static final String INVOICE_CREATE = "invoice:create";
    public static final String INVOICE_SIGN = "invoice:sign";
    public static final String INVOICE_APPROVE = "invoice:approve";
    public static final String INVOICE_SEND = "invoice:send";
    public static final String INVOICE_VOID = "invoice:void";
    public static final String PAYMENT_READ = "payment:read";
    public static final String PAYMENT_CREATE = "payment:create";
    public static final String CREDITNOTE_CREATE = "creditnote:create";

    private PermCode() {
    }
}
