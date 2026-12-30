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
