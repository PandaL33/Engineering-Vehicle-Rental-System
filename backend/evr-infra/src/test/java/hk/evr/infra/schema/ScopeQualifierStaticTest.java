package hk.evr.infra.schema;

import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.NoDataScope;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 静态自检：{@code @DataScope} 声明的限定名必须真的存在于 SQL 的 FROM/JOIN 子句里，
 * 且被声明为受控的语句**必须真的访问该资源表**（正反向都查）。
 *
 * <p>复审发现的两次事故（{@code pump_status_log} 注入 {@code pump.dept_id}、
 * {@code operator_license} 注入 {@code operator.dept_id}）都是"限定名与 SQL 别名不一致"，
 * 只有非 ALL 范围（仓库部/機手 DEPT）才会触发，单测若全用 ADMIN 永远发现不了。
 *
 * <p>覆盖面：注解 SQL（编译产物反射）+ {@code evr-app} 的 XML mapper（启动期同样登记 scope）。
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

    /** NC-02 补充：XML mapper 同样受控（启动期按 namespace 登记，单测不能漏）。 */
    @Test
    void xmlMappersFollowSameScopeRules() throws Exception {
        Optional<Path> dir = resolveXmlMapperDir();
        if (dir.isEmpty()) {
            return;
        }
        List<String> problems = new ArrayList<>();
        int[] checked = {0};
        try (Stream<Path> files = Files.list(dir.get())) {
            for (Path path : files.filter(p -> p.getFileName().toString().endsWith(".xml"))
                    .collect(Collectors.toList())) {
                checkXmlFile(path, problems, checked);
            }
        }
        assertThat(problems).as("XML mapper 的 scope 声明与 SQL 不一致").isEmpty();
        assertThat(checked[0]).as("XML mapper 覆蓋為空（路徑錯誤或全部被誤標 @NoDataScope）").isGreaterThan(0);
    }

    private Optional<Path> resolveXmlMapperDir() {
        Path candidate = Paths.get("..", "evr-app", "src", "main", "resources", "mapper");
        if (Files.isDirectory(candidate)) {
            return Optional.of(candidate);
        }
        candidate = Paths.get("evr-app", "src", "main", "resources", "mapper");
        return Files.isDirectory(candidate) ? Optional.of(candidate) : Optional.empty();
    }

    private void checkXmlFile(Path file, List<String> problems, int[] checked) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        Document doc = factory.newDocumentBuilder().parse(file.toFile());
        Element mapper = doc.getDocumentElement();
        String namespace = mapper.getAttribute("namespace");
        Class<?> type;
        try {
            type = Class.forName(namespace);
        } catch (ClassNotFoundException e) {
            return;
        }
        boolean typeNoScope = type.getAnnotation(NoDataScope.class) != null;
        DataScope typeScope = type.getAnnotation(DataScope.class);
        if (typeNoScope) {
            return;
        }
        NodeList children = mapper.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element)) {
                continue;
            }
            String tag = node.getNodeName().toLowerCase(Locale.ROOT);
            if (!List.of("select", "update", "delete", "insert").contains(tag)) {
                continue;
            }
            String id = ((Element) node).getAttribute("id");
            Method method = findMethod(type, id);
            if (method == null || method.getAnnotation(NoDataScope.class) != null) {
                continue;
            }
            DataScope scope = method.getAnnotation(DataScope.class) != null
                    ? method.getAnnotation(DataScope.class) : typeScope;
            if (scope == null || scope.alreadyScoped()) {
                continue;
            }
            check(file.getFileName().toString(), id, node.getTextContent(), scope, problems);
            checked[0]++;
        }
    }

    private Method findMethod(Class<?> type, String name) {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        return null;
    }

    private void check(String type, String method, String sql, DataScope scope, List<String> problems) {
        String table = scope.resource().table();
        String qualifier = scope.alias().isBlank() ? table : scope.alias();
        // 正向：声明了 qualifier 就必须有对应别名
        if (qualifier.equals(table)) {
            Matcher aliased = Pattern.compile("(?i)\\b(?:from|update)\\s+" + Pattern.quote(table)
                    + "\\s+([a-z_][a-z0-9_]*)").matcher(sql);
            if (aliased.find() && !KEYWORDS.contains(aliased.group(1).toLowerCase(Locale.ROOT))) {
                problems.add(type + "." + method + "：SQL 已把 " + table + " 起別名 " + aliased.group(1)
                        + "，但 @DataScope 未聲明 alias");
            }
        } else {
            boolean declared = Pattern.compile("(?i)\\b(?:from|update|join)\\s+" + Pattern.quote(table)
                    + "\\s+" + Pattern.quote(qualifier) + "\\b").matcher(sql).find();
            if (!declared) {
                problems.add(type + "." + method + "：scope 限定名 " + qualifier + " 在 SQL 中沒有對應的 "
                        + table + " 別名（非 ALL 範圍會 42703）");
            }
        }
        // 反向：受控语句必须真的访问该资源表（INSERT 不参与 scope 注入，故跳过）
        String command = commandOf(sql);
        if (command == null || "insert".equals(command)) {
            return;
        }
        String access = "update".equals(command)
                ? "(?i)\\bupdate\\s+" + Pattern.quote(table) + "\\b"
                : "(?i)\\b(?:from|join|using)\\s+" + Pattern.quote(table) + "\\b";
        if (!Pattern.compile(access).matcher(sql).find()) {
            problems.add(type + "." + method + "：@DataScope 声明資源 " + table
                    + "，但 SQL 並未訪問該表（scope 片段會注入到不相關語句）");
        }
    }

    private String commandOf(String sql) {
        String s = sql.trim();
        while (s.toLowerCase(Locale.ROOT).startsWith("<script>")) {
            s = s.substring("<script>".length()).trim();
        }
        String lower = s.toLowerCase(Locale.ROOT);
        for (String command : List.of("select", "update", "delete", "insert")) {
            if (lower.startsWith(command)) {
                return command;
            }
        }
        return null;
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
