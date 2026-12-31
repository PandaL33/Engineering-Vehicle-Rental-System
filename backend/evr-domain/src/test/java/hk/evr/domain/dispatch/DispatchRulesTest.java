package hk.evr.domain.dispatch;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

/** 硬约束纯判定（H-01/H-03/H-05、V-01/V-03～V-06）。 */
class DispatchRulesTest {

    private static final LocalDate WORK_DATE = LocalDate.of(2027, 1, 5);

    @Test
    void smallOperatorCannotDriveBigPump() {
        assertThat(DispatchRules.operatorLevel("SMALL", "BIG").ok()).isFalse();
        assertThat(DispatchRules.operatorLevel("BIG", "BIG").ok()).isTrue();
        assertThat(DispatchRules.operatorLevel("SMALL", "SMALL").ok()).isTrue();
    }

    @Test
    void operatorStatusMustBeAvailable() {
        assertThat(DispatchRules.operatorStatus("AVAILABLE").ok()).isTrue();
        assertThat(DispatchRules.operatorStatus("LEAVE").ok()).isFalse();
        assertThat(DispatchRules.operatorStatus(null).ok()).isFalse();
    }

    @Test
    void licenseCheckOnlyWhenSiteRequires() {
        assertThat(DispatchRules.operatorLicense(false, Collections.emptyList(), WORK_DATE).ok()).isTrue();
        assertThat(DispatchRules.operatorLicense(true, Collections.emptyList(), WORK_DATE).ok()).isFalse();
        assertThat(DispatchRules.operatorLicense(true,
                Arrays.asList(LocalDate.of(2027, 12, 31)), WORK_DATE).ok()).isTrue();
        assertThat(DispatchRules.operatorLicense(true,
                Arrays.asList(LocalDate.of(2026, 11, 30)), WORK_DATE).ok()).isFalse();
    }

    @Test
    void pumpModelOnlyConstrainedWhenSiteSpecifies() {
        assertThat(DispatchRules.pumpModel(null, "m1").ok()).isTrue();
        assertThat(DispatchRules.pumpModel("m1", "m1").ok()).isTrue();
        assertThat(DispatchRules.pumpModel("m1", "m2").ok()).isFalse();
    }

    @Test
    void footprintComparesBothDimensions() {
        BigDecimal l = new BigDecimal("11.5");
        BigDecimal w = new BigDecimal("4.8");
        assertThat(DispatchRules.pumpFootprint(l, w, null, null).ok()).isTrue();
        assertThat(DispatchRules.pumpFootprint(l, w, new BigDecimal("12.0"), new BigDecimal("5.0")).ok()).isTrue();
        assertThat(DispatchRules.pumpFootprint(l, w, new BigDecimal("10.0"), new BigDecimal("5.0")).ok()).isFalse();
    }

    @Test
    void chassisFallsBackToModelWhenPumpHasNoOverride() {
        BigDecimal siteMax = new BigDecimal("3.2");
        assertThat(DispatchRules.pumpChassis(null, new BigDecimal("3.0"), siteMax).ok()).isTrue();
        assertThat(DispatchRules.pumpChassis(new BigDecimal("3.5"), new BigDecimal("3.0"), siteMax).ok()).isFalse();
        assertThat(DispatchRules.pumpChassis(null, null, siteMax).ok()).isFalse();
        assertThat(DispatchRules.pumpChassis(null, null, null).ok()).isTrue();
    }

    @Test
    void inspectionIsValidThroughExpiryDay() {
        assertThat(DispatchRules.pumpInspection(true, WORK_DATE, WORK_DATE).ok()).isTrue();
        assertThat(DispatchRules.pumpInspection(true, WORK_DATE.minusDays(1), WORK_DATE).ok()).isFalse();
        assertThat(DispatchRules.pumpInspection(false, null, WORK_DATE).ok()).isTrue();
    }

    @Test
    void constraintMapsToStableErrorCode() {
        assertThat(DispatchRules.errorCodeFor(DispatchConstraint.V06)).isEqualTo("BIZ_422_V06_INSPECTION_EXPIRED");
        assertThat(DispatchRules.errorCodeFor(DispatchConstraint.H02)).isEqualTo("BIZ_422_H02_BLACKLIST");
    }
}
