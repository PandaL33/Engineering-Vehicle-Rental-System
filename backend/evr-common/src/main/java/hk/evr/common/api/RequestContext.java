package hk.evr.common.api;

/** 请求级上下文：requestId / ip / ua，供审计与错误包络回写（方案 §4.0、§9.5）。 */
public final class RequestContext {

    private static final ThreadLocal<RequestContext> CURRENT = new ThreadLocal<>();

    private final String requestId;
    private final String ip;
    private final String userAgent;

    public RequestContext(String requestId, String ip, String userAgent) {
        this.requestId = requestId;
        this.ip = ip;
        this.userAgent = userAgent;
    }

    public static void set(RequestContext ctx) {
        CURRENT.set(ctx);
    }

    public static RequestContext get() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static String currentRequestId() {
        RequestContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.requestId;
    }

    public String requestId() {
        return requestId;
    }

    public String ip() {
        return ip;
    }

    public String userAgent() {
        return userAgent;
    }
}
