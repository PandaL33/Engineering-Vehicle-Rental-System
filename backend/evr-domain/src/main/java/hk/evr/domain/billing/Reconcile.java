package hk.evr.domain.billing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 三层单据金额一致性校验（§3.7 / AC-30）。
 *
 * <p>口径：报价 → 销售订单 → Invoice 逐行深拷贝，因此
 * <ul>
 *   <li>行金额 = 数量 × 单价快照 − 行折扣（容差 0.00，不做四舍五入兼容）；</li>
 *   <li>单头合计 = Σ行金额 − 单头折扣；</li>
 *   <li>源行集合一一对应、无重复（防止一张施工單被重复计价）。</li>
 * </ul>
 * 任一层不满足即视为缺陷信号，由应用层翻译成 422，绝不"自动抹平差异"。
 *
 * <p>本类保持纯函数（evr-domain 不依赖 evr-common / Spring），返回问题清单而不是抛异常。
 */
public final class Reconcile {

    private Reconcile() {
    }

    /** 行级输入（与实体解耦，便于单测与三层复用）。 */
    public static final class Line {

        private final UUID sourceId;
        private final BigDecimal qty;
        private final BigDecimal unitPrice;
        private final BigDecimal discount;
        private final BigDecimal amount;

        public Line(UUID sourceId, BigDecimal qty, BigDecimal unitPrice, BigDecimal discount, BigDecimal amount) {
            this.sourceId = sourceId;
            this.qty = qty;
            this.unitPrice = unitPrice;
            this.discount = discount;
            this.amount = amount;
        }

        public UUID sourceId() {
            return sourceId;
        }

        public BigDecimal qty() {
            return qty;
        }

        public BigDecimal unitPrice() {
            return unitPrice;
        }

        public BigDecimal discount() {
            return discount;
        }

        public BigDecimal amount() {
            return amount;
        }
    }

    /** 逐行校验 qty × unitPrice − discount == amount；返回问题清单（空表示一致）。 */
    public static List<String> checkLines(List<Line> lines) {
        List<String> problems = new ArrayList<>();
        int index = 1;
        for (Line line : lines) {
            BigDecimal expected = zero(line.qty()).multiply(zero(line.unitPrice())).subtract(zero(line.discount()));
            if (expected.compareTo(zero(line.amount())) != 0) {
                problems.add("第 " + index + " 行金額不一致：數量×單價−折扣=" + expected.toPlainString()
                        + "，實得 " + zero(line.amount()).toPlainString());
            }
            if (zero(line.amount()).signum() < 0) {
                problems.add("第 " + index + " 行金額不可為負");
            }
            index++;
        }
        return problems;
    }

    /** 单头：Σ行金额 − 单头折扣 == total；返回问题清单。 */
    public static List<String> checkTotals(List<Line> lines, BigDecimal headerDiscount, BigDecimal total) {
        List<String> problems = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (Line line : lines) {
            sum = sum.add(zero(line.amount()));
        }
        BigDecimal expected = sum.subtract(zero(headerDiscount));
        if (expected.compareTo(zero(total)) != 0) {
            problems.add("單頭合計不一致：Σ行金額−折扣=" + expected.toPlainString()
                    + "，實得 " + zero(total).toPlainString());
        }
        return problems;
    }

    /** 源行必须非空且不重复（同一施工單/报价行不得被计价两次）；返回问题清单。 */
    public static List<String> checkSources(List<UUID> sourceIds) {
        List<String> problems = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        List<UUID> duplicates = new ArrayList<>();
        for (UUID id : sourceIds) {
            if (id == null) {
                problems.add("來源行標識不可為空");
                continue;
            }
            if (!seen.add(id)) {
                duplicates.add(id);
            }
        }
        if (!duplicates.isEmpty()) {
            problems.add("來源行重複：" + duplicates);
        }
        return problems;
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
