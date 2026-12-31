package hk.evr.domain.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 计价引擎（纯函数，§3.7 / §7.5）。
 *
 * <p>只做三件事，全部可单测、无副作用：
 * <ol>
 *   <li>{@link #split(BigDecimal)}：按标准台班与最低计费工时把实际工时拆成「正常/加班」；</li>
 *   <li>{@link #overtimeRate()}：加班单价 = 台班单价 × 倍数（1.5）；</li>
 *   <li>{@link #snapshot()}：行级冻结快照（JSONB），开单后不再随规则变更。</li>
 * </ol>
 * 金额一律 scale=2、HALF_UP；工时 scale=2，避免 7.5h/8h 之类小数在库中抖动。
 */
public final class PricingEngine {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final PricingRule rule;

    public PricingEngine(PricingRule rule) {
        this.rule = rule;
    }

    /** 工时拆分结果：billable 为计费工时（含最低计费补足）。 */
    public static final class WorkSplit {

        private final BigDecimal regularHours;
        private final BigDecimal overtimeHours;
        private final BigDecimal billableHours;

        WorkSplit(BigDecimal regularHours, BigDecimal overtimeHours, BigDecimal billableHours) {
            this.regularHours = regularHours;
            this.overtimeHours = overtimeHours;
            this.billableHours = billableHours;
        }

        public BigDecimal regularHours() {
            return regularHours;
        }

        public BigDecimal overtimeHours() {
            return overtimeHours;
        }

        public BigDecimal billableHours() {
            return billableHours;
        }
    }

    /** 按实际工时（可为小数）拆分；不足最低计费工时按最低工时计。 */
    public WorkSplit split(BigDecimal actualHours) {
        BigDecimal hours = actualHours == null ? ZERO : actualHours.max(ZERO);
        BigDecimal billable = hours.compareTo(rule.minChargeHours()) < 0 ? rule.minChargeHours() : hours;
        BigDecimal regular = billable.min(rule.standardHours());
        BigDecimal overtime = billable.subtract(rule.standardHours()).max(ZERO);
        return new WorkSplit(scale(regular), scale(overtime), scale(billable));
    }

    /**
     * 施工單口径：只按实际工时拆分（不套最低计费工时）。
     *
     * <p>施工單记录的是真实工时，最低计费是报价/开票口径，两者不能混用；
     * 否则 5 小时作业会在三联单上写成 8 小时，工人与客户对不上账。
     */
    public WorkSplit splitActual(BigDecimal actualHours) {
        BigDecimal hours = actualHours == null ? ZERO : actualHours.max(ZERO);
        BigDecimal regular = hours.min(rule.standardHours());
        BigDecimal overtime = hours.subtract(rule.standardHours()).max(ZERO);
        return new WorkSplit(scale(regular), scale(overtime), scale(hours));
    }

    /** 加班单价：台班单价 × 1.5（倍数来自规则，不写死）。 */
    public BigDecimal overtimeRate() {
        return rule.baseHourRate().multiply(rule.overtimeMultiplier()).setScale(2, RoundingMode.HALF_UP);
    }

    /** 夜间附加：按台班+加班金额的百分比计（规则为 0 时不生成该行）。 */
    public BigDecimal nightSurcharge(BigDecimal baseAmount) {
        if (rule.nightSurchargePct() == null || rule.nightSurchargePct().signum() == 0) {
            return ZERO;
        }
        return baseAmount.multiply(rule.nightSurchargePct())
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
    }

    /** 行级快照：只放计价所需字段，随行冻结（开单后切换规则不影响历史）。 */
    public Map<String, Object> snapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("code", rule.code());
        snapshot.put("standardHours", rule.standardHours());
        snapshot.put("overtimeMultiplier", rule.overtimeMultiplier());
        snapshot.put("minChargeHours", rule.minChargeHours());
        snapshot.put("baseHourRate", rule.baseHourRate());
        snapshot.put("nightSurchargePct", rule.nightSurchargePct());
        snapshot.put("holidaySurchargePct", rule.holidaySurchargePct());
        snapshot.put("towingFee", rule.towingFee());
        snapshot.put("hoseFeePerPerson", rule.hoseFeePerPerson());
        snapshot.put("currency", rule.currency());
        return snapshot;
    }

    /** 按台账单价与数量算金额（qty × unitPrice − 行折扣）。 */
    public static BigDecimal amount(BigDecimal qty, BigDecimal unitPrice, BigDecimal discount) {
        BigDecimal base = (qty == null ? ZERO : qty).multiply(unitPrice == null ? ZERO : unitPrice);
        BigDecimal off = discount == null ? ZERO : discount;
        return base.subtract(off).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
