package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.SiteBlacklistRow;
import hk.evr.infra.db.entity.SiteRow;
import hk.evr.infra.mapper.SiteMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** 地盤与黑名单仓储。 */
@Repository
public class SiteRepository {

    private final SiteMapper mapper;
    private final AuditWriter auditWriter;

    public SiteRepository(SiteMapper mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    public SiteRow get(UUID id) {
        SiteRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("site.read", "site", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public SiteRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<SiteRow> search(UUID customerId, String q, int page, int size) {
        return mapper.search(customerId, q, size, (page - 1) * size);
    }

    public long count(UUID customerId, String q) {
        return mapper.count(customerId, q);
    }

    public SiteRow create(SiteRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        row.setRequiresInspection(Boolean.TRUE.equals(row.getRequiresInspection()));
        row.setDefaultHoseWorkers(row.getDefaultHoseWorkers() == null ? 0 : row.getDefaultHoseWorkers());
        mapper.insert(row);
        auditWriter.ok("site.create", "site", row.getId().toString());
        return row;
    }

    public SiteRow update(SiteRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.update(row);
        if (affected != 1) {
            if (mapper.selectRawById(row.getId()) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        auditWriter.ok("site.update", "site", row.getId().toString());
        return row;
    }

    public List<SiteBlacklistRow> blacklist(UUID siteId) {
        get(siteId);
        return mapper.activeBlacklist(siteId);
    }

    public boolean isBlacklisted(UUID siteId, UUID operatorId) {
        return mapper.countActiveBlacklist(siteId, operatorId) > 0;
    }

    /** 地盤转场耗时（分钟）；未配置返回 null。 */
    public Integer transferMinutes(UUID fromSiteId, UUID toSiteId) {
        if (fromSiteId == null || toSiteId == null || fromSiteId.equals(toSiteId)) {
            return null;
        }
        return mapper.transferMinutes(fromSiteId, toSiteId);
    }

    public SiteBlacklistRow addBlacklist(UUID siteId, UUID operatorId, String reason, UUID actor) {
        SiteBlacklistRow row = new SiteBlacklistRow();
        row.setId(UuidV7.generate());
        row.setSiteId(siteId);
        row.setOperatorId(operatorId);
        row.setResourceType("OPERATOR");
        row.setReason(reason);
        row.setAddedBy(actor);
        mapper.insertBlacklist(row);
        auditWriter.ok("site.blacklist.add", "site_operator_blacklist", row.getId().toString());
        return row;
    }

    public void releaseBlacklist(UUID siteId, UUID id, UUID actor) {
        if (mapper.releaseBlacklist(id, siteId, actor) != 1) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        auditWriter.ok("site.blacklist.release", "site_operator_blacklist", id.toString());
    }
}
