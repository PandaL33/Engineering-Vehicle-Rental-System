package hk.evr.common.errors;

import java.util.Objects;

/** 字段级错误明细：{field, reason}。 */
public final class FieldDetail {

    private final String field;
    private final String reason;

    public FieldDetail(String field, String reason) {
        this.field = field;
        this.reason = reason;
    }

    public String field() {
        return field;
    }

    public String reason() {
        return reason;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof FieldDetail)) {
            return false;
        }
        FieldDetail that = (FieldDetail) o;
        return Objects.equals(field, that.field) && Objects.equals(reason, that.reason);
    }

    @Override
    public int hashCode() {
        return Objects.hash(field, reason);
    }

    @Override
    public String toString() {
        return "FieldDetail{field='" + field + "', reason='" + reason + "'}";
    }
}
