package hk.evr.domain.order;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 状态机（§6.1）：T09/T10/T11 的起止状态与不可达路径。 */
class OrderFsmTest {

    @Test
    void t09SubmitsFromConfirmedToAssigned() {
        assertThat(OrderFsm.allows("ASSIGN_SUBMIT", OrderStatus.OP_CONFIRMED)).isTrue();
        assertThat(OrderFsm.require("ASSIGN_SUBMIT").to()).isEqualTo(OrderStatus.ASSIGNED);
        assertThat(OrderFsm.allows("ASSIGN_SUBMIT", OrderStatus.OP_CONFIRMING)).isFalse();
    }

    @Test
    void t10AndT11BothStartFromAssigned() {
        assertThat(OrderFsm.require("DISPATCH_APPROVE").to()).isEqualTo(OrderStatus.DISPATCHED);
        assertThat(OrderFsm.require("DISPATCH_REJECT").to()).isEqualTo(OrderStatus.OP_CONFIRMED);
        assertThat(OrderFsm.allows("DISPATCH_APPROVE", OrderStatus.ASSIGNED)).isTrue();
        assertThat(OrderFsm.allows("DISPATCH_APPROVE", OrderStatus.OP_CONFIRMED)).isFalse();
        assertThat(OrderFsm.allows("DISPATCH_REJECT", OrderStatus.DISPATCHED)).isFalse();
    }

    @Test
    void departmentConfirmationsKeepDispatchedUntilAllSigned() {
        assertThat(OrderFsm.require("DEPT_CONFIRM").to()).isEqualTo(OrderStatus.DISPATCHED);
        assertThat(OrderFsm.require("DEPT_CONFIRM_ALL").to()).isEqualTo(OrderStatus.READY);
        assertThat(OrderFsm.require("DEPT_REJECT").to()).isEqualTo(OrderStatus.ASSIGNED);
    }

    @Test
    void unknownActionIsRejected() {
        assertThat(OrderFsm.byAction("NOPE")).isEmpty();
        assertThat(OrderFsm.allows("NOPE", OrderStatus.OP_CONFIRMED)).isFalse();
    }

    @Test
    void terminalStatusesHaveNoOutgoingEdge() {
        assertThat(OrderFsm.hasOutgoingEdge(OrderStatus.CANCELLED)).isFalse();
        assertThat(OrderFsm.hasOutgoingEdge(OrderStatus.CLOSED)).isFalse();
        assertThat(OrderFsm.hasOutgoingEdge(OrderStatus.OP_CONFIRMED)).isTrue();
        assertThat(OrderFsm.hasOutgoingEdge(OrderStatus.DISPATCHED)).isTrue();
    }
}
