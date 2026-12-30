package hk.evr.common.scope;

import java.util.UUID;

/**
 * 可判定「是否在当前用户数据范围内」的读取模型（仓储层详情二次校验用，方案 §5.3 ②）。
 *
 * <p>与 SQL 片段双份判定是刻意的：SQL 注入保证列表层不漏行，Java 判定保证详情/写路径
 * 即便绕过 SQL（例如按主键直取）也拿不到越权数据，并能把"改不到行"区分为 403 与 409。
 */
public interface ScopeVisible {

    /** 主键，用于审计留痕与写路径判定。 */
    UUID id();

    /** 行所属资源（决定按哪套规则判定）。 */
    Resource resource();

    /**
     * @param ctx   当前请求上下文
     * @param scope 该次操作解析出的数据范围（由 {@link ScopeContext#scopeOf} 得到）
     */
    boolean visibleTo(ScopeContext ctx, ScopeType scope);
}
