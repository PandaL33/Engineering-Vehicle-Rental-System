package hk.evr.infra.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeType;
import hk.evr.common.scope.ScopeVisible;

import java.util.UUID;

/**
 * 仓储基类：唯一允许直接使用 Mapper 的地方（方案 §2.3 第 2 条、§5.3 ②⑥）。
 *
 * <p>提供两件事：
 * <ol>
 *   <li><b>详情二次校验</b>：{@link #findVisible} 先按主键取（SQL 已注入 scope），取不到时用
 *       {@link #selectRaw} 回查原始行——存在但越权 → 403 {@code SEC_SCOPE_DENIED}（不返回任何业务字段），
 *       不存在 → 404。这样区分了"没有"和"无权"，且不会把越权伪装成 404。</li>
 *   <li><b>写路径断言</b>：{@link #afterWrite} 断言 affected == 1，否则按"越权(403) / 版本冲突(409)"
 *       给出明确错误，而不是静默 0 行（NC-09）。</li>
 * </ol>
 */
public abstract class ScopedRepository<T extends ScopeVisible, M extends BaseMapper<T>> {

    protected final M mapper;
    protected final AuditWriter auditWriter;

    protected ScopedRepository(M mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    /** 取原始行（不注入 scope），仅供本类做 403/404/409 判定。 */
    protected abstract T selectRaw(UUID id);

    /** 按主键取当前用户可见的行：不存在 404，越权 403，成功返回。 */
    protected T findVisible(UUID id, String perm, String action) {
        T row = mapper.selectById(id);
        if (row == null) {
            T raw = selectRaw(id);
            if (raw == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied(action, raw.resource().table(), id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        assertVisible(row, perm, action);
        return row;
    }

    /** 详情/列表上的第二道范围判定（与 SQL 片段同源，见各实体的 visibleTo）。 */
    protected void assertVisible(T row, String perm, String action) {
        ScopeContext ctx = ScopeContextHolder.require();
        ScopeType scope = ctx.scopeOf(row.resource(), perm);
        if (!row.visibleTo(ctx, scope)) {
            auditWriter.denied(action, row.resource().table(), String.valueOf(row.id()));
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
    }

    /** 写路径断言：affected 必须为 1（NC-09 第 2 道）。 */
    protected void afterWrite(int affected, UUID id, String perm, String action) {
        if (affected == 1) {
            return;
        }
        T raw = selectRaw(id);
        if (raw == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        // 在范围内却 0 行 → 版本号不匹配（或并发删除）
        assertVisible(raw, perm, action);
        throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
    }
}
