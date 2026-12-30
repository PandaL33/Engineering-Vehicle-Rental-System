package hk.evr.app.config;

import hk.evr.common.scope.ScopeFragmentFactory;
import hk.evr.common.scope.ScopeRegistry;
import hk.evr.infra.schema.JdbcSchemaCatalog;
import hk.evr.infra.schema.SchemaGuard;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;

/**
 * 启动自检（fail-fast）。
 *
 * <ol>
 *   <li><b>scope 登记完整性</b>：所有 SELECT/UPDATE/DELETE 语句必须声明 {@code @DataScope}
 *       或显式 {@code @NoDataScope}（方案 §5.3 "未登记的语句启动自检即失败"）；</li>
 *   <li><b>SchemaGuard</b>：扩展对象清单 + 片段列名存在性（方案 §3.14 / NC-02）。</li>
 * </ol>
 *
 * <p>注入 {@link Flyway} 只为声明依赖顺序：迁移先于自检完成。
 */
@Component
public class StartupGuard implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(StartupGuard.class);

    private final SqlSessionFactory sqlSessionFactory;
    private final ScopeRegistry scopeRegistry;
    private final ScopeFragmentFactory scopeFragmentFactory;
    private final DataSource dataSource;
    private final Flyway flyway;

    @Value("${evr.schema-guard.enabled:true}")
    private boolean schemaGuardEnabled;

    @Value("${evr.schema-guard.location:schema-guard/required-objects.txt}")
    private String manifestLocation;

    @Value("${evr.schema-guard.schema:public}")
    private String schema;

    public StartupGuard(SqlSessionFactory sqlSessionFactory, ScopeRegistry scopeRegistry,
                        ScopeFragmentFactory scopeFragmentFactory, DataSource dataSource, Flyway flyway) {
        this.sqlSessionFactory = sqlSessionFactory;
        this.scopeRegistry = scopeRegistry;
        this.scopeFragmentFactory = scopeFragmentFactory;
        this.dataSource = dataSource;
        this.flyway = flyway;
    }

    @Override
    public void afterPropertiesSet() {
        scopeRegistry.initialize(sqlSessionFactory.getConfiguration());
        List<String> violations = scopeRegistry.violations();
        if (!violations.isEmpty()) {
            throw new IllegalStateException("scope 登記自檢失敗（" + violations.size() + " 條）：\n - "
                    + String.join("\n - ", violations));
        }
        log.info("scope 登記自檢通過：{} 條語句受控，{} 條顯式豁免（flyway={}）",
                scopeRegistry.registered().size(), scopeRegistry.exemptions().size(),
                flyway.info().current() == null ? "none" : flyway.info().current().getVersion());

        if (schemaGuardEnabled) {
            new SchemaGuard(new JdbcSchemaCatalog(dataSource, schema), scopeRegistry, scopeFragmentFactory,
                    SchemaGuard.loadManifest(manifestLocation)).verify();
            log.info("SchemaGuard 自檢通過（schema={}，manifest={}）", schema, manifestLocation);
        } else {
            log.warn("SchemaGuard 已被關閉（evr.schema-guard.enabled=false），僅限本機除錯");
        }
    }
}
