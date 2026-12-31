package hk.evr.domain.billing;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 三层单据金额一致性：行金额 / 单头合计 / 来源行不重复。 */
class ReconcileTest {

    @Test
    void consistentLinesHaveNoProblems() {
        List<Reconcile.Line> lines = Arrays.asList(
                new Reconcile.Line(UUID.randomUUID(), new BigDecimal("8"), new BigDecimal("2600.00"),
                        BigDecimal.ZERO, new BigDecimal("20800.00")),
                new Reconcile.Line(UUID.randomUUID(), new BigDecimal("2"), new BigDecimal("4200.00"),
                        BigDecimal.ZERO, new BigDecimal("8400.00")));
        assertThat(Reconcile.checkLines(lines)).isEmpty();
        assertThat(Reconcile.checkTotals(lines, new BigDecimal("400.00"), new BigDecimal("28800.00"))).isEmpty();
    }

    @Test
    void lineRoundedDifferentlyIsReported() {
        List<Reconcile.Line> lines = Arrays.asList(
                new Reconcile.Line(UUID.randomUUID(), new BigDecimal("8"), new BigDecimal("2600.00"),
                        BigDecimal.ZERO, new BigDecimal("20801.00")));
        assertThat(Reconcile.checkLines(lines)).hasSize(1);
    }

    @Test
    void totalsDifferenceIsReported() {
        List<Reconcile.Line> lines = Arrays.asList(
                new Reconcile.Line(UUID.randomUUID(), new BigDecimal("8"), new BigDecimal("2600.00"),
                        BigDecimal.ZERO, new BigDecimal("20800.00")));
        assertThat(Reconcile.checkTotals(lines, BigDecimal.ZERO, new BigDecimal("20800.01"))).hasSize(1);
    }

    @Test
    void duplicateSourceIsReported() {
        UUID source = UUID.randomUUID();
        assertThat(Reconcile.checkSources(Arrays.asList(source, source))).hasSize(1);
        assertThat(Reconcile.checkSources(Arrays.asList(source, UUID.randomUUID()))).isEmpty();
        assertThat(Reconcile.checkSources(Arrays.asList(source, null))).hasSize(1);
    }
}
