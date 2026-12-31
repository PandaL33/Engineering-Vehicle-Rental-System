package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.OperatorCandidateRow;
import hk.evr.infra.db.entity.OperatorLicenseRow;
import hk.evr.infra.db.entity.OperatorRow;
import hk.evr.infra.mapper.OperatorMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 機手档案仓储。 */
@Repository
public class OperatorRepository {

    private final OperatorMapper mapper;
    private final AuditWriter auditWriter;

    public OperatorRepository(OperatorMapper mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    public OperatorRow get(UUID id) {
        OperatorRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("operator.read", "operator", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public OperatorRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<OperatorRow> search(String q, String level, String status, int page, int size) {
        return mapper.search(q, level, status, size, (page - 1) * size);
    }

    public long count(String q, String level, String status) {
        return mapper.count(q, level, status);
    }

    public List<OperatorCandidateRow> candidates(UUID siteId, UUID modelId, LocalDate workDate, String window,
                                                 String rawWindow, int bufferMin) {
        return mapper.candidates(siteId, modelId, workDate, window, rawWindow, bufferMin);
    }

    public OperatorRow create(OperatorRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        row.setStatus(row.getStatus() == null ? "AVAILABLE" : row.getStatus());
        row.setEmployment(row.getEmployment() == null ? "SELF" : row.getEmployment());
        mapper.insert(row);
        auditWriter.ok("operator.create", "operator", row.getId().toString());
        return row;
    }

    public OperatorRow update(OperatorRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.update(row);
        if (affected != 1) {
            if (mapper.selectRawById(row.getId()) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        auditWriter.ok("operator.update", "operator", row.getId().toString());
        return row;
    }

    public List<OperatorLicenseRow> licenses(UUID operatorId) {
        get(operatorId);
        return mapper.licenses(operatorId);
    }

    public OperatorLicenseRow addLicense(UUID operatorId, OperatorLicenseRow row, UUID actor) {
        get(operatorId);
        row.setId(UuidV7.generate());
        row.setOperatorId(operatorId);
        row.setVersion(0);
        row.setVerified(Boolean.TRUE.equals(row.getVerified()));
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        mapper.insertLicense(row);
        auditWriter.ok("operator.license.create", "operator_license", row.getId().toString());
        return row;
    }
}
