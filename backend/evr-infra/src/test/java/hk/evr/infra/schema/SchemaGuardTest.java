package hk.evr.infra.schema;

import hk.evr.common.scope.Resource;
import hk.evr.common.scope.ScopeFragmentFactory;
import hk.evr.common.scope.ScopeRegistry;
import hk.evr.common.scope.ScopeSpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SchemaGuard：对象清单断言 + scope 片段列名可校验（NC-02）。 */
class SchemaGuardTest {

    private final ScopeRegistry registry = new ScopeRegistry();
    private final ScopeFragmentFactory fragmentFactory = new ScopeFragmentFactory();

    @Test
    void passesWhenAllObjectsAndScopeColumnsExist() {
        FakeCatalog catalog = baselineCatalog();
        registry.register(new ScopeSpec("m.users", Resource.USER, "org:read", "u", false));
        registry.register(new ScopeSpec("m.depts", Resource.DEPARTMENT, "org:read", "d", false));

        SchemaGuard guard = new SchemaGuard(catalog, registry, fragmentFactory, manifest());
        assertThatCode(guard::verify).doesNotThrowAnyException();
    }

    @Test
    void detectsMissingColumnInManifest() {
        FakeCatalog catalog = baselineCatalog();
        catalog.columns.remove("app_user.operator_id");

        SchemaGuard guard = new SchemaGuard(catalog, registry, fragmentFactory, manifest());
        assertThatThrownBy(guard::verify)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺少列 app_user.operator_id");
    }

    @Test
    void detectsScopeFragmentReferencingUnknownColumn() {
        // 模拟"文档写了、代码引用、库里没有"的漂移：role 表缺 dept_code
        FakeCatalog catalog = baselineCatalog();
        catalog.columns.remove("role.dept_code");
        registry.register(new ScopeSpec("m.roles", Resource.ROLE, "org:read", "r", false));

        SchemaGuard guard = new SchemaGuard(catalog, registry, fragmentFactory, manifest());
        assertThatThrownBy(guard::verify)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("role.dept_code");
    }

    @Test
    void detectsMissingPartitionAndPartitionKey() {
        FakeCatalog catalog = baselineCatalog();
        catalog.partitionedTables.remove("audit_log");
        catalog.primaryKeys.put("audit_log", List.of("id"));

        List<String> problems = new SchemaGuard(catalog, registry, fragmentFactory, manifest())
                .verifyManifest(manifest());
        assertThat(problems).anyMatch(p -> p.contains("未按預期分區"));
        assertThat(problems).anyMatch(p -> p.contains("主鍵未包含"));
    }

    @Test
    void unknownDirectiveFailsFast() {
        FakeCatalog catalog = baselineCatalog();
        List<String> problems = new SchemaGuard(catalog, registry, fragmentFactory, manifest())
                .verifyManifest(List.of("view:ar_aging"));
        assertThat(problems).hasSize(1);
        assertThat(problems.get(0)).contains("未知的清單指令");
    }

    private List<String> manifest() {
        return List.of(
                "table:app_user",
                "column:app_user.operator_id",
                "index:uq_app_user_operator",
                "constraint:ck_app_user_level",
                "partition-parent:audit_log",
                "pk:audit_log:id,created_at");
    }

    private FakeCatalog baselineCatalog() {
        FakeCatalog catalog = new FakeCatalog();
        catalog.tables.addAll(List.of("app_user", "department", "role", "audit_log"));
        catalog.tables.forEach(t -> catalog.columns.add(t + ".id"));
        catalog.columns.addAll(List.of(
                "app_user.dept_id", "app_user.created_by", "app_user.operator_id", "app_user.level",
                "department.dept_id", "role.dept_code", "role.created_by",
                "audit_log.id", "audit_log.created_at"));
        catalog.indexes.add("uq_app_user_operator");
        catalog.constraints.add("ck_app_user_level");
        catalog.partitionedTables.add("audit_log");
        catalog.primaryKeys.put("audit_log", List.of("id", "created_at"));
        return catalog;
    }

    /** 替身结构目录：可精确控制"库里有什么"，用来验证断言真的会失败。 */
    static class FakeCatalog implements SchemaCatalog {

        final Set<String> tables = new HashSet<>();
        final Set<String> columns = new HashSet<>();
        final Set<String> indexes = new HashSet<>();
        final Set<String> constraints = new HashSet<>();
        final Set<String> partitionedTables = new HashSet<>();
        final java.util.Map<String, List<String>> primaryKeys = new java.util.HashMap<>();

        @Override
        public boolean tableExists(String table) {
            return tables.contains(table);
        }

        @Override
        public boolean columnExists(String table, String column) {
            return columns.contains(table + "." + column);
        }

        @Override
        public boolean indexExists(String index) {
            return indexes.contains(index);
        }

        @Override
        public boolean constraintExists(String constraint) {
            return constraints.contains(constraint);
        }

        @Override
        public boolean isPartitionedTable(String table) {
            return partitionedTables.contains(table);
        }

        @Override
        public List<String> primaryKeyColumns(String table) {
            return new ArrayList<>(primaryKeys.getOrDefault(table, Arrays.asList()));
        }
    }
}
