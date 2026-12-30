package hk.evr.common.rbac;

/**
 * 功能权限码（方案 §5.2）。
 *
 * <p>M0/M1 只落地组织与审计相关码；业务码随对应里程碑加入，命名口径
 * {@code 资源:动作}（如 {@code order:read}、{@code invoice:approve}）。
 */
public final class PermCode {

    // ---- M16 权限与组织 ----
    public static final String ORG_READ = "org:read";
    public static final String ORG_MANAGE = "org:manage";

    // ---- M20 审计 ----
    public static final String AUDIT_READ = "audit:read";

    private PermCode() {
    }
}
