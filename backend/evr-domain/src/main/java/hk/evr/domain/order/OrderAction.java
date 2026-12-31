package hk.evr.domain.order;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 声明式迁移表（方案 §6.1，对应需求 §5.3 的 T01–T40）。
 *
 * <p>M2 只落地派工段：T06/T07/T08（确认与取消/改期）与 T09/T10/T11（派工提交/审核/驳回），
 * 以及四部门会签的 T12–T17（部门任务推进用同一张表校验）。其余编号在后续里程碑追加，
 * 追加时只需往本枚举加一行，不在服务里写 if/else 拼状态。
 */
public enum OrderAction {

    CONFIRM_CALL("T06", "CONFIRM_CALL", "order:confirm",
            set(OrderStatus.OP_CONFIRMING), OrderStatus.OP_CONFIRMED),

    CANCEL("T07", "CANCEL", "order:cancel",
            set(OrderStatus.OP_CONFIRMING, OrderStatus.OP_CONFIRMED, OrderStatus.ASSIGNED,
                    OrderStatus.DISPATCHED, OrderStatus.READY),
            OrderStatus.CANCELLED),

    /** T08 改期：状态不变（S3 新日期），只写迁移流水。 */
    RESCHEDULE("T08", "RESCHEDULE", "order:update",
            set(OrderStatus.OP_CONFIRMING), OrderStatus.OP_CONFIRMING),

    /** T09 派工提交：由 DispatchService 在「全部需求行已派」时推进。 */
    ASSIGN_SUBMIT("T09", "ASSIGN_SUBMIT", "dispatch:assign",
            set(OrderStatus.OP_CONFIRMED), OrderStatus.ASSIGNED),

    /** T17a 驳回后重新提交派工（S5→S5 自环，会话签重开）。 */
    ASSIGN_RESUBMIT("T17a", "ASSIGN_RESUBMIT", "dispatch:assign",
            set(OrderStatus.ASSIGNED), OrderStatus.ASSIGNED),

    /** T10 负责人审核通过 → 下发四部门。 */
    DISPATCH_APPROVE("T10", "DISPATCH_APPROVE", "dispatch:approve",
            set(OrderStatus.ASSIGNED), OrderStatus.DISPATCHED),

    /** T11 负责人驳回 → 回待派工，释放占用。 */
    DISPATCH_REJECT("T11", "DISPATCH_REJECT", "dispatch:approve",
            set(OrderStatus.ASSIGNED), OrderStatus.OP_CONFIRMED),

    /** T12–T15 部门确认：状态不变，由部门任务聚合推进。 */
    DEPT_CONFIRM("T12-T15", "DEPT_CONFIRM", "task:approve",
            set(OrderStatus.DISPATCHED), OrderStatus.DISPATCHED),

    /** T17 任一部门驳回 → 回派工待审。 */
    DEPT_REJECT("T17", "DEPT_REJECT", "task:approve",
            set(OrderStatus.DISPATCHED), OrderStatus.ASSIGNED),

    /** T16 四部门全部确认（系统推进）→ 任务齐备。 */
    DEPT_CONFIRM_ALL("T16", "DEPT_CONFIRM_ALL", "system",
            set(OrderStatus.DISPATCHED), OrderStatus.READY),

    /** T20 施工單全部提交（系统推进）→ 待审核。 */
    WORKSHEET_SUBMIT("T20", "WORKSHEET_SUBMIT", "worksheet:submit",
            set(OrderStatus.READY), OrderStatus.WS_SUBMITTED),

    /** T21 施工單全部审核通过（系统推进）→ 可报价。 */
    WORKSHEET_APPROVE("T21", "WORKSHEET_APPROVE", "worksheet:approve",
            set(OrderStatus.WS_SUBMITTED), OrderStatus.WS_APPROVED),

    /** T22 报价通过（AP-8）→ 报价完成。 */
    QUOTATION_APPROVE("T22", "QUOTATION_APPROVE", "quotation:approve",
            set(OrderStatus.WS_APPROVED), OrderStatus.QUOTE_DONE),

    /** T23 财务销售订单通过（AP-9）→ 可开票。 */
    FIN_SO_APPROVE("T23", "FIN_SO_APPROVE", "finso:approve",
            set(OrderStatus.QUOTE_DONE), OrderStatus.SO_DONE),

    /** T24 Invoice 审批通过（AP-10）→ 已开票。 */
    INVOICE_APPROVE("T24", "INVOICE_APPROVE", "invoice:approve",
            set(OrderStatus.SO_DONE), OrderStatus.INVOICE_ISSUED);

    private final String transitionCode;
    private final String action;
    private final String perm;
    private final Set<String> from;
    private final String to;

    OrderAction(String transitionCode, String action, String perm, Set<String> from, String to) {
        this.transitionCode = transitionCode;
        this.action = action;
        this.perm = perm;
        this.from = from;
        this.to = to;
    }

    public String transitionCode() {
        return transitionCode;
    }

    public String action() {
        return action;
    }

    public String perm() {
        return perm;
    }

    public Set<String> from() {
        return from;
    }

    public String to() {
        return to;
    }

    public boolean allowedFrom(String status) {
        return from.contains(status);
    }

    private static Set<String> set(String... statuses) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(statuses)));
    }
}
