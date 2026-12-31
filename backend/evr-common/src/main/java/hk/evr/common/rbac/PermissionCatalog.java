package hk.evr.common.rbac;

import hk.evr.common.scope.ScopeType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 权限码目录（服务端真源）：角色配置接口据此校验"码存在 + 范围合法"，
 * 前端角色配置页也读同一份（避免前后端各写一套）。
 */
public final class PermissionCatalog {

    public static final class Entry {
        private final String code;
        private final String module;
        private final String label;
        private final List<ScopeType> allowedScopes;

        Entry(String code, String module, String label, List<ScopeType> allowedScopes) {
            this.code = code;
            this.module = module;
            this.label = label;
            this.allowedScopes = Collections.unmodifiableList(allowedScopes);
        }

        public String code() {
            return code;
        }

        public String module() {
            return module;
        }

        public String label() {
            return label;
        }

        public List<ScopeType> allowedScopes() {
            return allowedScopes;
        }
    }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    static {
        register(PermCode.ORG_READ, "M16", "組織架構檢視", ScopeType.SELF_CREATED, ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.ORG_MANAGE, "M16", "組織與權限維護", ScopeType.ALL);
        register(PermCode.AUDIT_READ, "M20", "審計日誌檢視", ScopeType.SELF_CREATED, ScopeType.DEPT);

        // ---- M1 客戶與地盤（§4.2） ----
        register(PermCode.CUSTOMER_READ, "M1", "客戶檔案檢視",
                ScopeType.SELF_CREATED, ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.CUSTOMER_CREATE, "M1", "客戶建檔", ScopeType.DEPT);
        register(PermCode.CUSTOMER_UPDATE, "M1", "客戶檔案編輯", ScopeType.DEPT);
        register(PermCode.SITE_READ, "M8", "地盤檔案檢視", ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.SITE_UPDATE, "M8", "地盤檔案編輯", ScopeType.DEPT);
        register(PermCode.SITE_BLACKLIST, "M8", "地盤黑名單維護", ScopeType.DEPT);

        // ---- M2 訂單與派工（§4.3 / §4.4） ----
        register(PermCode.ORDER_READ, "M2", "訂單檢視", ScopeType.SELF_OPERATOR, ScopeType.SELF_CREATED,
                ScopeType.DEPT, ScopeType.DEPT_DOWNSTREAM, ScopeType.ALL);
        register(PermCode.ORDER_CREATE, "M2", "訂單錄入", ScopeType.DEPT);
        register(PermCode.ORDER_UPDATE, "M2", "訂單編輯", ScopeType.DEPT);
        register(PermCode.ORDER_CONFIRM, "M3", "電話確認", ScopeType.DEPT);
        register(PermCode.ORDER_CANCEL, "M3", "訂單取消", ScopeType.DEPT);
        register(PermCode.DISPATCH_READ, "M4", "派工候選檢視", ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.DISPATCH_ASSIGN, "M4", "派工派車", ScopeType.DEPT);
        register(PermCode.DISPATCH_APPROVE, "M4", "派工審核", ScopeType.DEPT);
        register(PermCode.PUMP_READ, "M6", "泵車台賬檢視", ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.PUMP_UPDATE, "M6", "泵車台賬編輯", ScopeType.DEPT);
        register(PermCode.PUMP_STATUS, "M6", "泵車狀態變更", ScopeType.DEPT);
        register(PermCode.PUMP_MAINTENANCE, "M6", "維修工單", ScopeType.DEPT);
        register(PermCode.OPERATOR_READ, "M7", "機手檔案檢視", ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.OPERATOR_UPDATE, "M7", "機手檔案編輯", ScopeType.DEPT);
        register(PermCode.TASK_READ, "M9", "部門任務檢視", ScopeType.DEPT);
        register(PermCode.TASK_UPDATE, "M9", "部門任務安排", ScopeType.DEPT);
        register(PermCode.TASK_APPROVE, "M9", "部門任務確認/駁回", ScopeType.DEPT);
        register(PermCode.HOSE_ASSIGN, "M9", "散喉實派", ScopeType.DEPT);
        register(PermCode.ALERT_READ, "M9", "缺口告警檢視", ScopeType.ALL);

        // ---- M3 待辦中心與審批引擎（§3.8 / §6.2，B-03 動作歸屬由 ActionGuard 二次校驗） ----
        register(PermCode.APPROVAL_READ, "M3", "審批待辦與詳情檢視",
                ScopeType.SELF_CREATED, ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.APPROVAL_DECIDE, "M3", "審批通過/駁回",
                ScopeType.SELF_CREATED, ScopeType.DEPT, ScopeType.ALL);
        register(PermCode.APPROVAL_RESUME, "M3", "會簽升級後恢復（重派）", ScopeType.DEPT, ScopeType.ALL);
    }

    private PermissionCatalog() {
    }

    private static void register(String code, String module, String label, ScopeType... scopes) {
        List<ScopeType> allowed = new ArrayList<>();
        Collections.addAll(allowed, scopes);
        ENTRIES.put(code, new Entry(code, module, label, allowed));
    }

    public static List<Entry> entries() {
        return new ArrayList<>(ENTRIES.values());
    }

    public static Entry find(String code) {
        return ENTRIES.get(code);
    }

    public static boolean exists(String code) {
        return ENTRIES.containsKey(code);
    }

    public static boolean isScopeAllowed(String code, ScopeType scope) {
        Entry entry = ENTRIES.get(code);
        return entry != null && entry.allowedScopes().contains(scope);
    }
}
