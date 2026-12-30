package hk.evr.common.scope;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * scope 片段：只产出「占位符 + 参数 Map」，不做字符串拼接（方案 §5.3 NC-08）。
 *
 * <p>{@code sql} 里的参数一律是 {@code ?}，取值按 {@link #params()} 的插入顺序绑定；
 * {@link #declaredRefs()} 声明本片段引用的表.列，启动时由 SchemaGuard 校验存在性。
 */
public final class ScopeFragment {

    private static final ScopeFragment TRUE = new ScopeFragment("1 = 1", Collections.emptyMap(),
            Collections.emptyList());
    private static final ScopeFragment FALSE = new ScopeFragment("1 = 0", Collections.emptyMap(),
            Collections.emptyList());

    private final String sql;
    private final Map<String, Object> params;
    private final List<ColumnRef> declaredRefs;

    private ScopeFragment(String sql, Map<String, Object> params, List<ColumnRef> declaredRefs) {
        this.sql = sql;
        this.params = Collections.unmodifiableMap(new LinkedHashMap<>(params));
        this.declaredRefs = Collections.unmodifiableList(new ArrayList<>(declaredRefs));
    }

    public static ScopeFragment alwaysTrue() {
        return TRUE;
    }

    public static ScopeFragment alwaysFalse() {
        return FALSE;
    }

    public static Builder builder(String sql) {
        return new Builder(sql);
    }

    public String sql() {
        return sql;
    }

    public Map<String, Object> params() {
        return params;
    }

    public List<ColumnRef> declaredRefs() {
        return declaredRefs;
    }

    public boolean isAlwaysTrue() {
        return this == TRUE;
    }

    public boolean isAlwaysFalse() {
        return this == FALSE;
    }

    public static final class Builder {
        private final String sql;
        private final Map<String, Object> params = new LinkedHashMap<>();
        private final List<ColumnRef> refs = new ArrayList<>();

        private Builder(String sql) {
            this.sql = sql;
        }

        public Builder param(String name, Object value) {
            params.put(name, value);
            return this;
        }

        public Builder ref(String table, String column) {
            refs.add(new ColumnRef(table, column));
            return this;
        }

        public ScopeFragment build() {
            return new ScopeFragment(sql, params, refs);
        }
    }
}
