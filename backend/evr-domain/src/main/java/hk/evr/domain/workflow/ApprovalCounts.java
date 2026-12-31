package hk.evr.domain.workflow;

/**
 * 会签计数（§3.8 B-05 / NC-03 唯一口径）。
 *
 * <p>{@code alive} 只含 APPROVED/PENDING/REJECTED；<b>EXPIRED 既不算通过也不算存活</b>，
 * 因此一旦出现超时任务必然落入 {@code alive < expected} 的升级分支，绝不静默放行。
 *
 * <p>项目基线为 JDK 11（T-11），故不使用 record。
 */
public final class ApprovalCounts {

    private final int approved;
    private final int alive;
    private final int expired;
    private final int total;
    private final int expected;

    public ApprovalCounts(int approved, int alive, int expired, int total, int expected) {
        this.approved = approved;
        this.alive = alive;
        this.expired = expired;
        this.total = total;
        this.expected = expected;
    }

    public int approved() {
        return approved;
    }

    public int alive() {
        return alive;
    }

    public int expired() {
        return expired;
    }

    public int total() {
        return total;
    }

    public int expected() {
        return expected;
    }

    public boolean complete() {
        return approved == expected;
    }

    public boolean needsEscalation() {
        return !complete() && alive < expected;
    }

    public boolean waiting() {
        return !complete() && !needsEscalation();
    }
}
