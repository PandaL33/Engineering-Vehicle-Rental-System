package hk.evr.domain.billing;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** 计价引擎口径：8h 台班、1.5 倍加班、最低计费工时（AC-22）。 */
class PricingEngineTest {

    private final PricingEngine engine = new PricingEngine(new PricingRule("STANDARD",
            new BigDecimal("8.0"), new BigDecimal("1.5"), new BigDecimal("8.0"),
            new BigDecimal("2800.00"), new BigDecimal("0"), new BigDecimal("0"),
            new BigDecimal("800.00"), new BigDecimal("300.00"), "HKD"));

    @Test
    void standardEightHoursHasNoOvertime() {
        PricingEngine.WorkSplit split = engine.split(new BigDecimal("8"));
        assertThat(split.regularHours()).isEqualByComparingTo("8.00");
        assertThat(split.overtimeHours()).isEqualByComparingTo("0.00");
        assertThat(split.billableHours()).isEqualByComparingTo("8.00");
    }

    @Test
    void tenHoursSplitsEightPlusTwoOvertime() {
        PricingEngine.WorkSplit split = engine.split(new BigDecimal("10"));
        assertThat(split.regularHours()).isEqualByComparingTo("8.00");
        assertThat(split.overtimeHours()).isEqualByComparingTo("2.00");
    }

    @Test
    void belowMinimumChargeIsBilledAsMinimum() {
        // 实际 5.5h，最低计费 8h：按 8h 计，不产生加班
        PricingEngine.WorkSplit split = engine.split(new BigDecimal("5.5"));
        assertThat(split.billableHours()).isEqualByComparingTo("8.00");
        assertThat(split.overtimeHours()).isEqualByComparingTo("0.00");
    }

    @Test
    void fractionalHoursAreRoundedHalfUpToTwoDecimals() {
        PricingEngine.WorkSplit split = engine.split(new BigDecimal("9.125"));
        assertThat(split.overtimeHours()).isEqualByComparingTo("1.13");
    }

    @Test
    void overtimeRateUsesMultiplierFromRule() {
        assertThat(engine.overtimeRate()).isEqualByComparingTo("4200.00");
    }

    @Test
    void amountSubtractsLineDiscount() {
        assertThat(PricingEngine.amount(new BigDecimal("8"), new BigDecimal("2600.00"),
                new BigDecimal("100.00"))).isEqualByComparingTo("20700.00");
    }

    @Test
    void snapshotFreezesRuleFields() {
        assertThat(engine.snapshot()).containsEntry("standardHours", new BigDecimal("8.0"))
                .containsEntry("overtimeMultiplier", new BigDecimal("1.5"));
    }
}
