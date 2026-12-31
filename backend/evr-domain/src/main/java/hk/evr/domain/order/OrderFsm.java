package hk.evr.domain.order;

import java.util.Arrays;
import java.util.Optional;

/**
 * 状态机唯一入口（方案 §6.1）：动作查找 + 前置状态校验，不写 if/else 拼状态。
 *
 * <p>可达性自检见 {@code OrderFsmTest}：每个非终态至少要有一条出边，T06–T17 必须能找到对应动作。
 */
public final class OrderFsm {

    private OrderFsm() {
    }

    public static Optional<OrderAction> byAction(String action) {
        return Arrays.stream(OrderAction.values())
                .filter(a -> a.action().equalsIgnoreCase(action))
                .findFirst();
    }

    public static OrderAction require(String action) {
        return byAction(action).orElseThrow(() -> new IllegalArgumentException("未知的狀態動作：" + action));
    }

    public static boolean allows(String action, String currentStatus) {
        return byAction(action).map(a -> a.allowedFrom(currentStatus)).orElse(false);
    }

    public static boolean hasOutgoingEdge(String status) {
        return Arrays.stream(OrderAction.values()).anyMatch(a -> a.allowedFrom(status));
    }
}
