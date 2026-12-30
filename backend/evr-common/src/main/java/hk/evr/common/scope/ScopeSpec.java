package hk.evr.common.scope;

import java.util.Objects;

/** 一条 MyBatis 语句的 scope 登记信息。 */
public final class ScopeSpec {

    private final String statementId;
    private final Resource resource;
    private final String perm;
    private final String alias;
    private final boolean alreadyScoped;

    public ScopeSpec(String statementId, Resource resource, String perm, String alias, boolean alreadyScoped) {
        this.statementId = statementId;
        this.resource = Objects.requireNonNull(resource, "resource");
        this.perm = Objects.requireNonNull(perm, "perm");
        this.alias = alias == null ? "" : alias;
        this.alreadyScoped = alreadyScoped;
    }

    public String statementId() {
        return statementId;
    }

    public Resource resource() {
        return resource;
    }

    public String perm() {
        return perm;
    }

    public String alias() {
        return alias;
    }

    public boolean alreadyScoped() {
        return alreadyScoped;
    }

    /** 片段里的限定前缀：有别名用别名，否则用表名。 */
    public String qualifier() {
        return alias.isEmpty() ? resource.table() : alias;
    }
}
