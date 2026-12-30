package hk.evr.common.scope;

import hk.evr.common.rbac.UserLevel;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.ResultMap;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.mapping.SqlSource;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 拦截器语义：INSERT 在 update 签名放行、UPDATE/DELETE 注入、clone 不改原对象（R-4 / NC-08 / NC-09）。 */
class DataScopeInterceptorTest {

    private static final UUID USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID DEPT_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String STATEMENT_ID = "hk.evr.infra.mapper.UserMapper.searchUsers";

    private Configuration configuration;
    private ScopeRegistry registry;
    private DataScopeInterceptor interceptor;
    private Executor executor;
    private final List<Object[]> captured = new ArrayList<>();

    @BeforeEach
    void setUp() {
        configuration = new Configuration();
        registry = new ScopeRegistry();
        interceptor = new DataScopeInterceptor(registry, new ScopeFragmentFactory());
        captured.clear();
        executor = (Executor) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Executor.class},
                (proxy, method, args) -> {
                    captured.add(args);
                    return method.getReturnType() == int.class ? 1 : null;
                });
        ScopeContextHolder.set(ScopeContext.builder(USER_ID, DEPT_ID, "OPS", UserLevel.MEMBER)
                .permission("org:read", ScopeType.DEPT)
                .permission("org:manage", ScopeType.DEPT)
                .build());
    }

    @AfterEach
    void tearDown() {
        ScopeContextHolder.clear();
    }

    @Test
    void insertIsNeverRewritten() throws Throwable {
        MappedStatement insert = statement(SqlCommandType.INSERT, "INSERT INTO app_user (id, name) VALUES (?, ?)", 2);
        executeUpdate(insert);
        assertThat(captured).hasSize(1);
        assertThat(captured.get(0)[0]).isSameAs(insert);
    }

    @Test
    void updateIsRewrittenWithoutMutatingCachedStatement() throws Throwable {
        register("org:manage");
        String original = "UPDATE app_user SET name = ? WHERE id = ? AND version = ?";
        MappedStatement update = statement(SqlCommandType.UPDATE, original, 3);
        executeUpdate(update);

        MappedStatement passed = (MappedStatement) captured.get(0)[0];
        assertThat(passed).isNotSameAs(update);
        assertThat(passed.getId()).isEqualTo(update.getId());
        BoundSql boundSql = passed.getBoundSql(param());
        assertThat(boundSql.getSql()).contains("AND (u.dept_id = ?)");
        assertThat(boundSql.getParameterMappings()).hasSize(4);
        assertThat(update.getSqlSource()).isNotInstanceOf(ScopeSqlSource.class);
    }

    @Test
    void selectAddsPredicateBeforeOrderBy() throws Throwable {
        register("org:read");
        MappedStatement select = statement(SqlCommandType.SELECT,
                "SELECT u.* FROM app_user u WHERE u.status = ? ORDER BY u.created_at LIMIT ?", 2);
        executeQuery(select);

        MappedStatement passed = (MappedStatement) captured.get(0)[0];
        String sql = passed.getBoundSql(param()).getSql();
        assertThat(sql).contains("AND (u.dept_id = ?) ORDER BY u.created_at");
        assertThat(sql.indexOf("AND (u.dept_id")).isLessThan(sql.indexOf("ORDER BY"));
    }

    @Test
    void allScopeLeavesStatementUntouched() throws Throwable {
        register("org:read");
        ScopeContextHolder.set(ScopeContext.builder(USER_ID, DEPT_ID, "OPS", UserLevel.ADMIN)
                .permission("org:read", ScopeType.ALL).build());
        MappedStatement select = statement(SqlCommandType.SELECT, "SELECT * FROM app_user", 0);
        executeQuery(select);
        assertThat(captured.get(0)[0]).isSameAs(select);
    }

    @Test
    void deleteIsRewritten() throws Throwable {
        register("org:manage");
        MappedStatement delete = statement(SqlCommandType.DELETE, "DELETE FROM app_user WHERE id = ?", 1);
        executeUpdate(delete);
        assertThat(((MappedStatement) captured.get(0)[0]).getBoundSql(param()).getSql())
                .contains("AND (u.dept_id = ?)");
    }

    @Test
    void withoutContextNothingHappens() throws Throwable {
        register("org:read");
        ScopeContextHolder.clear();
        MappedStatement select = statement(SqlCommandType.SELECT, "SELECT * FROM app_user", 0);
        executeQuery(select);
        assertThat(captured.get(0)[0]).isSameAs(select);
    }

    private void register(String perm) {
        registry.register(new ScopeSpec(STATEMENT_ID, Resource.USER, perm, "u", false));
    }

    private Map<String, Object> param() {
        Map<String, Object> param = new HashMap<>();
        param.put("status", "ACTIVE");
        return param;
    }

    private void executeUpdate(MappedStatement ms) throws Throwable {
        Method method = Executor.class.getMethod("update", MappedStatement.class, Object.class);
        interceptor.intercept(new Invocation(executor, method, new Object[]{ms, param()}));
    }

    private void executeQuery(MappedStatement ms) throws Throwable {
        Method method = Executor.class.getMethod("query", MappedStatement.class, Object.class,
                RowBounds.class, ResultHandler.class);
        interceptor.intercept(new Invocation(executor, method, new Object[]{ms, param(), RowBounds.DEFAULT, null}));
    }

    private MappedStatement statement(SqlCommandType type, String sql, int placeholders) {
        List<ParameterMapping> mappings = new ArrayList<>();
        for (int i = 0; i < placeholders; i++) {
            mappings.add(new ParameterMapping.Builder(configuration, "p" + i, String.class).build());
        }
        SqlSource sqlSource = parameterObject -> new BoundSql(configuration, sql, mappings, parameterObject);
        ResultMap resultMap = new ResultMap.Builder(configuration, "rm", String.class, new ArrayList<>()).build();
        return new MappedStatement.Builder(configuration, STATEMENT_ID, sqlSource, type)
                .resultMaps(List.of(resultMap))
                .build();
    }
}
