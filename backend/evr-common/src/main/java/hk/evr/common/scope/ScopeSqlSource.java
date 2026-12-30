package hk.evr.common.scope;

import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.SqlSource;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.type.ObjectTypeHandler;
import org.apache.ibatis.type.TypeHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 带 scope 谓词的 SqlSource：在原语句上追加 {@code AND (...)}，并把片段的 {@code ?} 参数
 * 作为 additionalParameter 注册（不影响原 parameterObject 的类型与绑定方式）。
 */
public final class ScopeSqlSource implements SqlSource {

    private static final String PARAM_PREFIX = "__scope_";

    private final Configuration configuration;
    private final SqlSource delegate;
    private final ScopeFragment fragment;

    public ScopeSqlSource(Configuration configuration, SqlSource delegate, ScopeFragment fragment) {
        this.configuration = configuration;
        this.delegate = delegate;
        this.fragment = fragment;
    }

    public ScopeFragment fragment() {
        return fragment;
    }

    @Override
    public BoundSql getBoundSql(Object parameterObject) {
        BoundSql origin = delegate.getBoundSql(parameterObject);
        SqlRewriter.Rewrite rewrite = SqlRewriter.appendPredicate(origin.getSql(), fragment.sql());

        List<ParameterMapping> mappings = new ArrayList<>(origin.getParameterMappings());
        BoundSql bound = new BoundSql(configuration, rewrite.sql(), mappings, parameterObject);
        origin.getAdditionalParameters().forEach(bound::setAdditionalParameter);

        int inserted = 0;
        for (Map.Entry<String, Object> entry : fragment.params().entrySet()) {
            String name = PARAM_PREFIX + inserted;
            Object value = entry.getValue();
            Class<?> javaType = value == null ? Object.class : value.getClass();
            ParameterMapping mapping = new ParameterMapping.Builder(configuration, name, javaType)
                    .typeHandler(resolveTypeHandler(javaType))
                    .build();
            mappings.add(rewrite.parameterIndex() + inserted, mapping);
            bound.setAdditionalParameter(name, value);
            inserted++;
        }
        return bound;
    }

    /**
     * MyBatis 默认注册表不含 {@code java.util.UUID} 等类型，直接用 javaType 反查会抛
     * "Type handler was null"。这里退化为 {@link ObjectTypeHandler}（按运行时值 setObject，
     * PostgreSQL 驱动可直接处理 uuid），避免因类型注册表差异导致注入失败。
     */
    private TypeHandler<?> resolveTypeHandler(Class<?> javaType) {
        TypeHandler<?> handler = configuration.getTypeHandlerRegistry().getTypeHandler(javaType);
        return handler != null ? handler : new ObjectTypeHandler();
    }
}
