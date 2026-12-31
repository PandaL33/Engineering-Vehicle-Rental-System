package hk.evr.domain.billing;

import java.math.BigDecimal;

/**
 * 计价规则快照（§3.7 / §7.5）。
 *
 * <p>口径来自需求文档：标准台班 8 小时，超出部分按 1.5 倍计加班；不足最低计费工时按最低工时计。
 * 规则按 code + 生效区间版本化，开单时以本对象冻结进行级快照，之后切换规则不改变历史金额。
 *
 * <p>项目基线为 JDK 11（T-11），故不使用 record。
 */
public final class PricingRule {

    private final String code;
    private final BigDecimal standardHours;
    private final BigDecimal overtimeMultiplier;
    private final BigDecimal minChargeHours;
    private final BigDecimal baseHourRate;
    private final BigDecimal nightSurchargePct;
    private final BigDecimal holidaySurchargePct;
    private final BigDecimal towingFee;
    private final BigDecimal hoseFeePerPerson;
    private final String currency;

    public PricingRule(String code, BigDecimal standardHours, BigDecimal overtimeMultiplier,
                       BigDecimal minChargeHours, BigDecimal baseHourRate, BigDecimal nightSurchargePct,
                       BigDecimal holidaySurchargePct, BigDecimal towingFee, BigDecimal hoseFeePerPerson,
                       String currency) {
        this.code = code;
        this.standardHours = standardHours;
        this.overtimeMultiplier = overtimeMultiplier;
        this.minChargeHours = minChargeHours;
        this.baseHourRate = baseHourRate;
        this.nightSurchargePct = nightSurchargePct;
        this.holidaySurchargePct = holidaySurchargePct;
        this.towingFee = towingFee;
        this.hoseFeePerPerson = hoseFeePerPerson;
        this.currency = currency;
    }

    public String code() {
        return code;
    }

    public BigDecimal standardHours() {
        return standardHours;
    }

    public BigDecimal overtimeMultiplier() {
        return overtimeMultiplier;
    }

    public BigDecimal minChargeHours() {
        return minChargeHours;
    }

    public BigDecimal baseHourRate() {
        return baseHourRate;
    }

    public BigDecimal nightSurchargePct() {
        return nightSurchargePct;
    }

    public BigDecimal holidaySurchargePct() {
        return holidaySurchargePct;
    }

    public BigDecimal towingFee() {
        return towingFee;
    }

    public BigDecimal hoseFeePerPerson() {
        return hoseFeePerPerson;
    }

    public String currency() {
        return currency;
    }
}
