package hk.evr.common.scope;

import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.Configuration;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * scope 登记表：MyBatis 语句 id → {@link ScopeSpec}（方案 §5.3）。
 *
 * <p>由启动自检 {@code ScopeRegistryInitializer} 在 SqlSessionFactory 建好后填充；
 * 任何 SELECT/UPDATE/DELETE 语句未登记也未显式豁免，都算违规，启动直接失败。
 */
public final class ScopeRegistry {

    private final Map<String, ScopeSpec> byStatementId = new TreeMap<>();
    private final Map<String, String> exemptions = new TreeMap<>();
    private final List<String> violations = new ArrayList<>();
    private volatile boolean initialized;

    /** 扫描 Mapper 注解并做完整性自检；可重复调用（幂等）。 */
    public synchronized void initialize(Configuration configuration) {
        byStatementId.clear();
        exemptions.clear();
        violations.clear();

        Collection<Class<?>> mappers = configuration.getMapperRegistry().getMappers();
        Map<String, DataScope> namespaceScope = new LinkedHashMap<>();
        Map<String, NoDataScope> namespaceExempt = new LinkedHashMap<>();
        for (Class<?> mapper : mappers) {
            DataScope typeScope = mapper.getAnnotation(DataScope.class);
            NoDataScope typeExempt = mapper.getAnnotation(NoDataScope.class);
            if (typeScope != null) {
                namespaceScope.put(mapper.getName(), typeScope);
            }
            if (typeExempt != null) {
                namespaceExempt.put(mapper.getName(), typeExempt);
            }
            scanMapper(mapper, typeScope, typeExempt);
        }

        Set<String> seen = new LinkedHashSet<>();
        for (Object item : configuration.getMappedStatements()) {
            if (!(item instanceof MappedStatement)) {
                continue;
            }
            MappedStatement ms = (MappedStatement) item;
            String id = ms.getId();
            if (!seen.add(id) || id.startsWith("!")) {
                continue;
            }
            SqlCommandType type = ms.getSqlCommandType();
            if (type != SqlCommandType.SELECT && type != SqlCommandType.UPDATE && type != SqlCommandType.DELETE) {
                continue;
            }
            if (byStatementId.containsKey(id) || exemptions.containsKey(id)) {
                continue;
            }
            // MyBatis-Plus 会注入接口里未显式声明的方法（如 deleteByIds），按命名空间声明兜底
            String namespace = id.contains(".") ? id.substring(0, id.lastIndexOf('.')) : id;
            DataScope typeScope = namespaceScope.get(namespace);
            NoDataScope typeExempt = namespaceExempt.get(namespace);
            if (typeScope != null) {
                byStatementId.put(id, new ScopeSpec(id, typeScope.resource(), typeScope.perm(), typeScope.alias(),
                        typeScope.alreadyScoped()));
            } else if (typeExempt != null) {
                exemptions.put(id, typeExempt.value());
            } else {
                violations.add(id + " (" + type + ") 未登记 scope：请在该 Mapper 方法/接口上加 @DataScope 或 @NoDataScope");
            }
        }
        initialized = true;
    }

    private void scanMapper(Class<?> mapper, DataScope typeScope, NoDataScope typeExempt) {
        String namespace = mapper.getName();

        for (Method method : mapper.getMethods()) {
            if (method.getDeclaringClass() == Object.class || method.isDefault() || method.isBridge()
                    || method.isSynthetic()) {
                continue;
            }
            String statementId = namespace + "." + method.getName();
            NoDataScope methodExempt = method.getAnnotation(NoDataScope.class);
            if (methodExempt != null) {
                exemptions.put(statementId, methodExempt.value());
                continue;
            }
            DataScope methodScope = method.getAnnotation(DataScope.class);
            DataScope effective = methodScope != null ? methodScope : typeScope;
            if (effective != null) {
                byStatementId.put(statementId, new ScopeSpec(statementId, effective.resource(), effective.perm(),
                        effective.alias(), effective.alreadyScoped()));
            } else if (typeExempt != null) {
                exemptions.put(statementId, typeExempt.value());
            }
        }
    }

    public boolean isInitialized() {
        return initialized;
    }

    /** 直接登记一条语句（单测/工具用；生产由 {@link #initialize} 扫描注解填充）。 */
    public synchronized void register(ScopeSpec spec) {
        byStatementId.put(spec.statementId(), spec);
    }

    public ScopeSpec find(String statementId) {
        return byStatementId.get(statementId);
    }

    public Map<String, ScopeSpec> registered() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(byStatementId));
    }

    public Map<String, String> exemptions() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(exemptions));
    }

    public List<String> violations() {
        return Collections.unmodifiableList(new ArrayList<>(violations));
    }

    /** 已被实际语句引用到的资源（SchemaGuard 仅校验这些资源的列名，未落库资源留待后续里程碑）。 */
    public Set<Resource> activeResources() {
        Set<Resource> resources = new LinkedHashSet<>();
        byStatementId.values().forEach(spec -> resources.add(spec.resource()));
        return resources;
    }
}
