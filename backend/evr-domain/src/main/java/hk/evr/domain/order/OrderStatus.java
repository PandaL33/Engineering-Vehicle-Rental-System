package hk.evr.domain.order;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 订单聚合状态码（需求 §5.1，18 态 + VOID）。 */
public final class OrderStatus {

    public static final String NEW = "NEW";
    public static final String CUST_PENDING = "CUST_PENDING";
    public static final String OP_CONFIRMING = "OP_CONFIRMING";
    public static final String OP_CONFIRMED = "OP_CONFIRMED";
    public static final String ASSIGNED = "ASSIGNED";
    public static final String DISPATCHED = "DISPATCHED";
    public static final String READY = "READY";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String WS_SUBMITTED = "WS_SUBMITTED";
    public static final String WS_APPROVED = "WS_APPROVED";
    public static final String QUOTE_DONE = "QUOTE_DONE";
    public static final String SO_DONE = "SO_DONE";
    public static final String INVOICE_ISSUED = "INVOICE_ISSUED";
    public static final String AR_SENT = "AR_SENT";
    public static final String PARTIAL_PAID = "PARTIAL_PAID";
    public static final String CLOSED = "CLOSED";
    public static final String CANCELLED = "CANCELLED";
    public static final String TERMINATED = "TERMINATED";
    public static final String ON_HOLD = "ON_HOLD";
    public static final String VOID = "VOID";

    /** 需求行 4 态（行级只做可见性与守卫依据，不复制 18 态）。 */
    public static final String REQ_PENDING = "PENDING";
    public static final String REQ_ASSIGNED = "ASSIGNED";
    public static final String REQ_DONE = "DONE";
    public static final String REQ_CANCELLED = "CANCELLED";

    private static final Set<String> TERMINAL = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(CANCELLED, CLOSED, VOID)));

    private OrderStatus() {
    }

    public static boolean isTerminal(String status) {
        return TERMINAL.contains(status);
    }

    public static List<String> terminalStatuses() {
        return Arrays.asList(CANCELLED, CLOSED, VOID);
    }
}
