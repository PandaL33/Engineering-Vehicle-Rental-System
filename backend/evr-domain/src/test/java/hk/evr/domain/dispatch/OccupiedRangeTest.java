package hk.evr.domain.dispatch;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 时段计算唯一出口（B-07 / M-04）：跨零点、缓冲、相邻不重叠。 */
class OccupiedRangeTest {

    @Test
    void sameDayWindowKeepsHongKongDate() {
        OccupiedRange range = OccupiedRange.window(LocalDate.of(2027, 1, 5),
                LocalTime.of(9, 0), LocalTime.of(18, 0));

        assertThat(range.minutes()).isEqualTo(540);
        assertThat(range.hkDate()).isEqualTo(LocalDate.of(2027, 1, 5));
        assertThat(range.toPgRange()).startsWith("[2027-01-05T01:00:00Z,");
    }

    @Test
    void crossMidnightGoesToNextDay() {
        OccupiedRange range = OccupiedRange.window(LocalDate.of(2027, 1, 5),
                LocalTime.of(22, 0), LocalTime.of(2, 0));

        assertThat(range.minutes()).isEqualTo(240);
        assertThat(range.hkDate()).isEqualTo(LocalDate.of(2027, 1, 5));
        assertThat(range.to().atZone(OccupiedRange.HONG_KONG).toLocalDate()).isEqualTo(LocalDate.of(2027, 1, 6));
    }

    @Test
    void bufferExpandsBothSides() {
        OccupiedRange plain = OccupiedRange.window(LocalDate.of(2027, 1, 5),
                LocalTime.of(9, 0), LocalTime.of(18, 0));
        OccupiedRange buffered = OccupiedRange.of(LocalDate.of(2027, 1, 5),
                LocalTime.of(9, 0), LocalTime.of(18, 0), 30, 45);

        assertThat(buffered.minutes() - plain.minutes()).isEqualTo(75);
        assertThat(buffered.from()).isEqualTo(plain.from().minusSeconds(1800));
        assertThat(buffered.to()).isEqualTo(plain.to().plusSeconds(2700));
    }

    @Test
    void adjacentWindowsDoNotOverlapButOneMinuteDoes() {
        OccupiedRange morning = OccupiedRange.window(LocalDate.of(2027, 1, 5),
                LocalTime.of(8, 0), LocalTime.of(12, 0));
        OccupiedRange afternoon = OccupiedRange.window(LocalDate.of(2027, 1, 5),
                LocalTime.of(12, 0), LocalTime.of(16, 0));
        OccupiedRange overlapping = OccupiedRange.window(LocalDate.of(2027, 1, 5),
                LocalTime.of(11, 59), LocalTime.of(16, 0));

        assertThat(morning.overlaps(afternoon)).isFalse();
        assertThat(morning.overlaps(overlapping)).isTrue();
    }
}
