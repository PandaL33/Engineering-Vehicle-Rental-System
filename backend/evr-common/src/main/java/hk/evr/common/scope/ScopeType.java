package hk.evr.common.scope;

/**
 * 数据范围枚举（方案 §5.1）。
 *
 * <p>{@code SELF} 仅作兼容别名存在，映射到 SELF_OPERATOR；新配置一律写具体值。
 */
public enum ScopeType {

    SELF_OPERATOR("SELF_OPERATOR", 1),
    SELF_CREATED("SELF_CREATED", 2),
    DEPT_CUSTOMER("DEPT_CUSTOMER", 3),
    DEPT_DOWNSTREAM("DEPT_DOWNSTREAM", 3),
    DEPT("DEPT", 4),
    ALL("ALL", 5);

    private final String dbValue;
    private final int rank;

    ScopeType(String dbValue, int rank) {
        this.dbValue = dbValue;
        this.rank = rank;
    }

    public String dbValue() {
        return dbValue;
    }

    /** 一人多角色时取"最宽"范围：rank 越大越宽。 */
    public int rank() {
        return rank;
    }

    public static ScopeType fromDb(String value) {
        if (value == null) {
            return null;
        }
        if ("SELF".equals(value)) {
            return SELF_OPERATOR;
        }
        for (ScopeType t : values()) {
            if (t.dbValue.equals(value)) {
                return t;
            }
        }
        return null;
    }
}
