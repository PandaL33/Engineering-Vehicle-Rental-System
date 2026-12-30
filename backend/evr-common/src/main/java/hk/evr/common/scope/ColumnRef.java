package hk.evr.common.scope;

import java.util.Objects;

/** 片段引用的「表.列」，供 SchemaGuard 逐项查 information_schema.columns（方案 §5.3 NC-02）。 */
public final class ColumnRef {

    private final String table;
    private final String column;

    public ColumnRef(String table, String column) {
        this.table = table;
        this.column = column;
    }

    public String table() {
        return table;
    }

    public String column() {
        return column;
    }

    public String qualified() {
        return table + "." + column;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ColumnRef)) {
            return false;
        }
        ColumnRef that = (ColumnRef) o;
        return table.equals(that.table) && column.equals(that.column);
    }

    @Override
    public int hashCode() {
        return Objects.hash(table, column);
    }

    @Override
    public String toString() {
        return qualified();
    }
}
