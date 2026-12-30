package hk.evr.infra.audit;

import hk.evr.common.api.RequestContext;
import hk.evr.common.audit.AuditWriter;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.AuditLogRow;
import hk.evr.infra.mapper.AuditLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.PostConstruct;

/**
 * 审计落库（audit_log，append-only）。
 *
 * <p>用 REQUIRES_NEW 独立事务：越权 403 会回滚主事务，若共用事务则"越权记录"会一起消失（P-08 失效）。
 * 审计写入失败只告警、不阻断主链路。
 */
@Component
public class DbAuditWriter implements AuditWriter {

    private static final Logger log = LoggerFactory.getLogger(DbAuditWriter.class);

    private final AuditLogMapper auditLogMapper;
    private final PlatformTransactionManager transactionManager;
    private TransactionTemplate requiresNew;

    public DbAuditWriter(AuditLogMapper auditLogMapper, PlatformTransactionManager transactionManager) {
        this.auditLogMapper = auditLogMapper;
        this.transactionManager = transactionManager;
    }

    @PostConstruct
    void init() {
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void denied(String action, String objectType, String objectId) {
        write(action, objectType, objectId, "DENIED");
    }

    @Override
    public void ok(String action, String objectType, String objectId) {
        write(action, objectType, objectId, "OK");
    }

    private void write(String action, String objectType, String objectId, String result) {
        try {
            AuditLogRow row = new AuditLogRow();
            ScopeContext ctx = ScopeContextHolder.get();
            row.setId(UuidV7.generate());
            row.setActorId(ctx == null ? null : ctx.userId());
            row.setActorDept(ctx == null ? null : ctx.deptCode());
            row.setAction(action);
            row.setObjectType(objectType);
            row.setObjectId(parseUuid(objectId));
            row.setResult(result);
            row.setExtra("{}");
            RequestContext rc = RequestContext.get();
            if (rc != null) {
                row.setRequestId(rc.requestId());
                row.setIp(rc.ip());
                row.setUa(rc.userAgent());
            }
            requiresNew.executeWithoutResult(status -> auditLogMapper.insertAudit(row));
        } catch (RuntimeException e) {
            log.warn("audit write failed action={} result={} objectType={} objectId={}", action, result,
                    objectType, objectId, e);
        }
    }

    private java.util.UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return java.util.UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
