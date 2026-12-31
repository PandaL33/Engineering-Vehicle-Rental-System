package hk.evr.domain.dispatch;

/** 候选逐项校验结果（§3.11：前端按 ok/not ok 渲染，不允许静默放行）。 */
public final class ConstraintCheck {

    private final DispatchConstraint constraint;
    private final boolean ok;
    private final String reason;

    private ConstraintCheck(DispatchConstraint constraint, boolean ok, String reason) {
        this.constraint = constraint;
        this.ok = ok;
        this.reason = reason;
    }

    public static ConstraintCheck pass(DispatchConstraint c) {
        return new ConstraintCheck(c, true, null);
    }

    public static ConstraintCheck fail(DispatchConstraint c, String reason) {
        return new ConstraintCheck(c, false, reason);
    }

    public DispatchConstraint constraint() {
        return constraint;
    }

    public String code() {
        return constraint.code();
    }

    public String label() {
        return constraint.label();
    }

    public boolean ok() {
        return ok;
    }

    public String reason() {
        return reason;
    }
}
