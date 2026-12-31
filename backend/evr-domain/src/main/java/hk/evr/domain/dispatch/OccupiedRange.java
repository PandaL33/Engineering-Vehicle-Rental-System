package hk.evr.domain.dispatch;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

/**
 * 作业时段 → 占用区间的<b>唯一计算出口</b>（方案 §3.10 M-04 + B-07）。
 *
 * <p>规则：
 * <ul>
 *   <li>{@code workDate} 是香港当地日期，{@code timeFrom/timeTo} 是香港当地时刻；</li>
 *   <li>{@code timeTo <= timeFrom} 视为跨零点到次日（夜班）；</li>
 *   <li>缓冲叠加：起点减 {@code bufferBefore}、终点加 {@code bufferAfter}（单向取大由调用方保证）；</li>
 *   <li>输出左闭右开区间，对应 PG {@code tstzrange '[)'}。</li>
 * </ul>
 * 代码评审禁止在其它位置直接拼 {@code date + time} 或裸写 {@code ::timestamptz}（B-07）。
 */
public final class OccupiedRange {

    public static final ZoneId HONG_KONG = ZoneId.of("Asia/Hong_Kong");

    private final Instant from;
    private final Instant to;

    private OccupiedRange(Instant from, Instant to) {
        this.from = from;
        this.to = to;
    }

    public static OccupiedRange of(LocalDate workDate, LocalTime timeFrom, LocalTime timeTo,
                                   int bufferBeforeMin, int bufferAfterMin) {
        LocalDateTime start = LocalDateTime.of(workDate, timeFrom);
        LocalDate endDate = timeTo.isAfter(timeFrom) ? workDate : workDate.plusDays(1);
        LocalDateTime end = LocalDateTime.of(endDate, timeTo);
        Instant from = start.atZone(HONG_KONG).toInstant().minusSeconds(bufferBeforeMin * 60L);
        Instant to = end.atZone(HONG_KONG).toInstant().plusSeconds(bufferAfterMin * 60L);
        return new OccupiedRange(from, to);
    }

    /** 不含缓冲的权威窗口（订单需求行 {@code window_start_at/window_end_at}）。 */
    public static OccupiedRange window(LocalDate workDate, LocalTime timeFrom, LocalTime timeTo) {
        return of(workDate, timeFrom, timeTo, 0, 0);
    }

    /** 已有绝对时刻（维修计划等）直接构造。 */
    public static OccupiedRange of(Instant from, Instant to) {
        if (!to.isAfter(from)) {
            throw new IllegalArgumentException("占用区间必须 non-empty");
        }
        return new OccupiedRange(from, to);
    }

    public Instant from() {
        return from;
    }

    public Instant to() {
        return to;
    }

    /** PG {@code tstzrange} 字面量（用于 JDBC 参数）。 */
    public String toPgRange() {
        return "[" + from + "," + to + ")";
    }

    /** 香港日期下界（用于缺口聚合与日历）。 */
    public LocalDate hkDate() {
        return from.atZone(HONG_KONG).toLocalDate();
    }

    /** 两个区间是否实际重叠（左闭右开：相邻不算重叠）。 */
    public boolean overlaps(OccupiedRange other) {
        return from.isBefore(other.to) && other.from.isBefore(to);
    }

    public long minutes() {
        return (to.toEpochMilli() - from.toEpochMilli()) / 60000L;
    }

    @Override
    public String toString() {
        return toPgRange();
    }
}
