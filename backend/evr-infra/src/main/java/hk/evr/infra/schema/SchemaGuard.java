package hk.evr.infra.schema;

import hk.evr.common.scope.ColumnRef;
import hk.evr.common.scope.Resource;
import hk.evr.common.scope.ScopeFragmentFactory;
import hk.evr.common.scope.ScopeRegistry;
import org.springframework.core.io.ClassPathResource;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 启动期结构自检（方案 §3.14 第 2 条、§5.3 NC-02、§12 数据校验层）。
 *
 * <p>两类断言，任一失败即拒绝启动（fail-fast，而不是运行期报 42703）：
 * <ol>
 *   <li><b>扩展对象清单</b>：表 / 列 / 索引 / 约束 / 分区父表 / 主键包含分区键（{@code schema-guard/required-objects.txt}）；</li>
 *   <li><b>scope 片段列名</b>：对当前已登记语句涉及的全部资源，逐条校验
 *       {@link hk.evr.common.scope.ScopeFragment#declaredRefs()} 里的「表.列」真实存在。</li>
 * </ol>
 */
public class SchemaGuard {

    private static final String DEFAULT_MANIFEST = "schema-guard/required-objects.txt";

    private final SchemaCatalog catalog;
    private final ScopeRegistry registry;
    private final ScopeFragmentFactory fragmentFactory;
    private final List<String> manifest;

    public SchemaGuard(SchemaCatalog catalog, ScopeRegistry registry, ScopeFragmentFactory fragmentFactory,
                       List<String> manifest) {
        this.catalog = catalog;
        this.registry = registry;
        this.fragmentFactory = fragmentFactory;
        this.manifest = manifest;
    }

    public static SchemaGuard forDataSource(DataSource dataSource, String schema, ScopeRegistry registry,
                                            ScopeFragmentFactory fragmentFactory) {
        return new SchemaGuard(new JdbcSchemaCatalog(dataSource, schema), registry, fragmentFactory,
                loadManifest(null));
    }

    public static List<String> loadManifest(String location) {
        String path = (location == null || location.isBlank()) ? DEFAULT_MANIFEST : location;
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException("SchemaGuard 清單缺失：" + path);
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            return reader.lines()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new IllegalStateException("SchemaGuard 清單讀取失敗：" + path, e);
        }
    }

    /** 执行全部断言；失败抛出含逐条原因的异常。 */
    public void verify() {
        List<String> problems = new ArrayList<>();
        problems.addAll(verifyManifest(manifest));
        problems.addAll(verifyScopeColumns());
        if (!problems.isEmpty()) {
            throw new IllegalStateException("SchemaGuard 啟動自檢失敗（" + problems.size() + " 項）：\n - "
                    + String.join("\n - ", problems));
        }
    }

    public List<String> verifyManifest(List<String> lines) {
        List<String> problems = new ArrayList<>();
        for (String line : lines) {
            String[] parts = line.split(":", 3);
            String kind = parts[0].trim();
            switch (kind) {
                case "table":
                    if (!catalog.tableExists(parts[1].trim())) {
                        problems.add("缺少表 " + parts[1].trim());
                    }
                    break;
                case "column": {
                    String[] tc = parts[1].trim().split("\\.");
                    if (tc.length != 2 || !catalog.columnExists(tc[0], tc[1])) {
                        problems.add("缺少列 " + parts[1].trim());
                    }
                    break;
                }
                case "index":
                    if (!catalog.indexExists(parts[1].trim())) {
                        problems.add("缺少索引 " + parts[1].trim());
                    }
                    break;
                case "constraint":
                    if (!catalog.constraintExists(parts[1].trim())) {
                        problems.add("缺少約束 " + parts[1].trim());
                    }
                    break;
                case "partition-parent":
                    if (!catalog.isPartitionedTable(parts[1].trim())) {
                        problems.add("表 " + parts[1].trim() + " 未按預期分區（relkind != 'p'）");
                    }
                    break;
                case "pk": {
                    String table = parts[1].trim();
                    List<String> expected = Arrays.stream(parts[2].split(","))
                            .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toList());
                    List<String> actual = catalog.primaryKeyColumns(table);
                    if (!actual.containsAll(expected)) {
                        problems.add("表 " + table + " 主鍵未包含 " + expected + "（實際 " + actual + "）");
                    }
                    break;
                }
                default:
                    problems.add("未知的清單指令：" + line);
            }
        }
        return problems;
    }

    /** NC-02：scope 片段引用的列必须真实存在（只校验已登记语句涉及到的资源）。 */
    public List<String> verifyScopeColumns() {
        List<String> problems = new ArrayList<>();
        for (Resource resource : registry.activeResources()) {
            for (ColumnRef ref : fragmentFactory.declaredRefs(resource)) {
                if (!catalog.columnExists(ref.table(), ref.column())) {
                    problems.add("scope 片段引用不存在的列 " + ref.qualified() + "（resource=" + resource + "）");
                }
            }
        }
        return problems;
    }
}
