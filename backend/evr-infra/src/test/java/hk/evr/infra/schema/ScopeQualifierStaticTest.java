package hk.evr.infra.schema;

import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 静态自检：{@code @DataScope} 声明的限定名必须真的存在于 SQL 的 FROM/UPDATE 子句里。
 *
 * <p>复审发现的两次事故（{@code pump_status_log} 注入 {@code pump.dept_id}、
 * {@code operator_license} 注入 {@code operator.dept_id}）都是"限定名与 SQL 别名不一致"，
 * 只有非 ALL 范围（仓库部/機手 DEPT）才会触发，单测若全用 ADMIN 永远发现不了。
 * 这个自检在编译产物上做反射扫描，新写 SQL 忘记补 alias 会直接让构建失败。
 */
class ScopeQualifierStaticTest {

    private static final Set<String> KEYWORDS = Set.of(
            "where", "set", "on", "join", "left", "right", "inner", "outer", "cross", "full",
            "order", "group", "limit", "offset", "using", "values", "select", "and", "or", "union");

    @Test
    void dataScopeQualifierMustResolveToSqlTableOrAlias() throws Exception {
        Path dir = Paths.get("target", "classes", "hk", "evr", "infra", "mapper");
        assertThat(Files.isDirectory(dir)).as("先跑 test-compile 生成 class").isTrue();

        List<String> problems = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path path : files.filter(p -> p.getFileName().toString().endsWith(".class"))
                    .collect(Collectors.toList())) {
                String simpleName = path.getFileName().toString().replace(".class", "");
                Class<?> type = Class.forName("hk.evr.infra.mapper." + simpleName);
                boolean typeNoScope = type.getAnnotation(NoDataScope.class) != null;
                DataScope typeScope = type.getAnnotation(DataScope.class);
                for (Method method : type.getDeclaredMethods()) {
                    if (method.getAnnotation(NoDataScope.class) != null || typeNoScope) {
                        continue;
                    }
                    DataScope scope = method.getAnnotation(DataScope.class) != null
                            ? method.getAnnotation(DataScope.class) : typeScope;
                    String sql = sqlOf(method);
                    if (sql == null || scope == null || scope.alreadyScoped()) {
                        continue;
                    }
                    check(simpleName, method.getName(), sql, scope, problems);
                }
            }
        }
        assertThat(problems).as("scope 限定名与 SQL 不一致").isEmpty();
    }

    private void check(String type, String method, String sql, DataScope scope, List<String> problems) {
        String table = scope.resource().table();
        String qualifier = scope.alias().isBlank() ? table : scope.alias();
        if (qualifier.equals(table)) {
            Matcher aliased = Pattern.compile("(?i)\\b(?:from|update)\\s+" + Pattern.quote(table)
                    + "\\s+([a-z_][a-z0-9_]*)").matcher(sql);
            if (aliased.find() && !KEYWORDS.contains(aliased.group(1).toLowerCase(Locale.ROOT))) {
                problems.add(type + "." + method + "：SQL 已把 " + table + " 起別名 " + aliased.group(1)
                        + "，但 @DataScope 未聲明 alias");
            }
            return;
        }
        boolean declared = Pattern.compile("(?i)\\b(?:from|update|join)\\s+" + Pattern.quote(table)
                + "\\s+" + Pattern.quote(qualifier) + "\\b").matcher(sql).find();
        if (!declared) {
            problems.add(type + "." + method + "：scope 限定名 " + qualifier + " 在 SQL 中沒有對應的 "
                    + table + " 別名（非 ALL 範圍會 42703）");
        }
    }

    private String sqlOf(Method method) {
        List<String> parts = new ArrayList<>();
        Select select = method.getAnnotation(Select.class);
        if (select != null) {
            parts.addAll(List.of(select.value()));
        }
        Update update = method.getAnnotation(Update.class);
        if (update != null) {
            parts.addAll(List.of(update.value()));
        }
        Insert insert = method.getAnnotation(Insert.class);
        if (insert != null) {
            parts.addAll(List.of(insert.value()));
        }
        Delete delete = method.getAnnotation(Delete.class);
        if (delete != null) {
            parts.addAll(List.of(delete.value()));
        }
        return parts.isEmpty() ? null : String.join("\n", parts);
    }
}
