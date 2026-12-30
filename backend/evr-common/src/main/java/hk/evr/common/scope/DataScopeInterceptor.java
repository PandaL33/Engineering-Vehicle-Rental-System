package hk.evr.common.scope;

import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 数据范围拦截器（方案 §5.3 ①，含 R-4 / NC-08 / NC-09 全部修正）。
 *
 * <p>关键点：
 * <ol>
 *   <li><b>命令类型分流</b>：Executor.update 同时承载 INSERT/UPDATE/DELETE，只有 UPDATE/DELETE 注入；
 *       给 INSERT 追加 WHERE 会直接语法错误（R-4）。SELECT 只走 query 分支。</li>
 *   <li><b>clone 而非改写</b>：{@link MappedStatement} 是全局缓存对象，直接改会让并发用户串味（NC-08）。</li>
 *   <li><b>已含片段不重复注入</b>：{@link ScopeSpec#alreadyScoped()} 或上一层已包装为
 *       {@link ScopeSqlSource} 时直接放行。</li>
 *   <li><b>未登记语句</b>运行期放行、启动期失败：拦截器不猜语义，完整性由
 *       {@code ScopeRegistryInitializer} 保证（fail-fast 而非运行期静默全表可见）。</li>
 * </ol>
 */
@Intercepts({
        @Signature(type = Executor.class, method = "query",
                args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
        @Signature(type = Executor.class, method = "update",
                args = {MappedStatement.class, Object.class})
})
public class DataScopeInterceptor implements Interceptor {

    private static final Logger log = LoggerFactory.getLogger(DataScopeInterceptor.class);

    private final ScopeRegistry registry;
    private final ScopeFragmentFactory fragmentFactory;

    public DataScopeInterceptor(ScopeRegistry registry, ScopeFragmentFactory fragmentFactory) {
        this.registry = registry;
        this.fragmentFactory = fragmentFactory;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        Object[] args = invocation.getArgs();
        MappedStatement ms = (MappedStatement) args[0];
        SqlCommandType commandType = ms.getSqlCommandType();
        boolean querySignature = args.length == 4;

        // R-4：写路径只对 UPDATE/DELETE 注入；INSERT（含 selectKey 的 SELECT）一律放行
        if (!querySignature && commandType != SqlCommandType.UPDATE && commandType != SqlCommandType.DELETE) {
            return invocation.proceed();
        }
        if (querySignature && commandType != SqlCommandType.SELECT) {
            return invocation.proceed();
        }

        ScopeContext ctx = ScopeContextHolder.get();
        if (ctx == null) {
            return invocation.proceed();
        }
        ScopeSpec spec = registry.find(ms.getId());
        if (spec == null || spec.alreadyScoped()) {
            return invocation.proceed();
        }
        if (ms.getSqlSource() instanceof ScopeSqlSource) {
            return invocation.proceed();
        }

        ScopeFragment fragment = fragmentFactory.build(spec, ctx);
        if (fragment.isAlwaysTrue()) {
            return invocation.proceed();
        }

        MappedStatement scoped = cloneWithWhere(ms, fragment);
        args[0] = scoped;
        if (log.isDebugEnabled()) {
            log.debug("scope inject statement={} resource={} fragment={}", ms.getId(), spec.resource(),
                    fragment.sql());
        }
        return invocation.proceed();
    }

    /** 复制一份 MappedStatement，只替换 SqlSource（不修改全局缓存对象）。 */
    static MappedStatement cloneWithWhere(MappedStatement ms, ScopeFragment fragment) {
        ScopeSqlSource sqlSource = new ScopeSqlSource(ms.getConfiguration(), ms.getSqlSource(), fragment);
        MappedStatement.Builder builder = new MappedStatement.Builder(ms.getConfiguration(), ms.getId(), sqlSource,
                ms.getSqlCommandType())
                .resource(ms.getResource())
                .fetchSize(ms.getFetchSize())
                .timeout(ms.getTimeout())
                .statementType(ms.getStatementType())
                .parameterMap(ms.getParameterMap())
                .resultMaps(ms.getResultMaps())
                .resultSetType(ms.getResultSetType())
                .flushCacheRequired(ms.isFlushCacheRequired())
                .useCache(ms.isUseCache())
                .cache(ms.getCache())
                .keyGenerator(ms.getKeyGenerator())
                .databaseId(ms.getDatabaseId())
                .lang(ms.getLang())
                .resultOrdered(ms.isResultOrdered());
        if (ms.getKeyProperties() != null) {
            builder.keyProperty(String.join(",", ms.getKeyProperties()));
        }
        if (ms.getKeyColumns() != null) {
            builder.keyColumn(String.join(",", ms.getKeyColumns()));
        }
        if (ms.getResultSets() != null) {
            builder.resultSets(String.join(",", ms.getResultSets()));
        }
        return builder.build();
    }
}
