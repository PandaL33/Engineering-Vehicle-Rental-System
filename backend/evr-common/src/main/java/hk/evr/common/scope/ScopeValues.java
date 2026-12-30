package hk.evr.common.scope;

import java.util.UUID;

/** 片段构建所需的上下文取值（与 {@link ScopeContext} 解耦，便于单测与 SchemaGuard 用哑值探测）。 */
public final class ScopeValues {

    private final UUID userId;
    private final UUID deptId;
    private final String deptCode;
    private final UUID operatorId;

    public ScopeValues(UUID userId, UUID deptId, String deptCode, UUID operatorId) {
        this.userId = userId;
        this.deptId = deptId;
        this.deptCode = deptCode;
        this.operatorId = operatorId;
    }

    public static ScopeValues of(ScopeContext ctx) {
        return new ScopeValues(ctx.userId(), ctx.deptId(), ctx.deptCode(), ctx.operatorId());
    }

    /** 仅用于声明式探测（列名/占位符结构），不参与真实查询。 */
    public static ScopeValues dummy() {
        return new ScopeValues(new UUID(1L, 1L), new UUID(2L, 2L), "OPS", new UUID(3L, 3L));
    }

    public UUID userId() {
        return userId;
    }

    public UUID deptId() {
        return deptId;
    }

    public String deptCode() {
        return deptCode;
    }

    public UUID operatorId() {
        return operatorId;
    }
}
