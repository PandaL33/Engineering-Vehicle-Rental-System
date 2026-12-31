package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.MaintenanceOrderRow;
import hk.evr.infra.db.entity.PumpCandidateRow;
import hk.evr.infra.db.entity.PumpModelRow;
import hk.evr.infra.db.entity.PumpRow;
import hk.evr.infra.db.entity.PumpStatusLogRow;
import hk.evr.infra.mapper.PumpMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 泵車台账仓储（含状态流水、维修工单、候选）。 */
@Repository
public class PumpRepository {

    private final PumpMapper mapper;
    private final AuditWriter auditWriter;

    public PumpRepository(PumpMapper mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    public PumpRow get(UUID id) {
        PumpRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("pump.read", "pump", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public PumpRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<PumpRow> search(String q, String adminStatus, UUID modelId, int page, int size) {
        return mapper.search(q, adminStatus, modelId, size, (page - 1) * size);
    }

    public long count(String q, String adminStatus, UUID modelId) {
        return mapper.count(q, adminStatus, modelId);
    }

    public PumpRow create(PumpRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        row.setAdminStatus(row.getAdminStatus() == null ? "ACTIVE" : row.getAdminStatus());
        row.setOwnerType(row.getOwnerType() == null ? "SELF" : row.getOwnerType());
        mapper.insert(row);
        auditWriter.ok("pump.create", "pump", row.getId().toString());
        return row;
    }

    public PumpRow update(PumpRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.update(row);
        if (affected != 1) {
            if (mapper.selectRawById(row.getId()) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        auditWriter.ok("pump.update", "pump", row.getId().toString());
        return row;
    }

    /** 人工状态变更（NI-07：派生状态不写库）。affected=0 说明状态已被并发修改。 */
    public void changeAdminStatus(UUID pumpId, String from, String to, String reason, String refType,
                                  UUID refId, UUID actor) {
        if (mapper.updateAdminStatus(pumpId, from, to, actor) != 1) {
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        PumpStatusLogRow log = new PumpStatusLogRow();
        log.setId(UuidV7.generate());
        log.setPumpId(pumpId);
        log.setFromStatus(from);
        log.setToStatus(to);
        log.setEventType("ADMIN");
        log.setReason(reason);
        log.setRefType(refType);
        log.setRefId(refId);
        log.setChangedBy(actor);
        mapper.insertStatusLog(log);
    }

    public void logStatus(UUID pumpId, String from, String to, String eventType, String reason, UUID actor) {
        PumpStatusLogRow log = new PumpStatusLogRow();
        log.setId(UuidV7.generate());
        log.setPumpId(pumpId);
        log.setFromStatus(from);
        log.setToStatus(to);
        log.setEventType(eventType);
        log.setReason(reason);
        log.setChangedBy(actor);
        mapper.insertStatusLog(log);
    }

    public List<PumpStatusLogRow> statusLog(UUID pumpId) {
        get(pumpId);
        return mapper.statusLog(pumpId);
    }

    public List<PumpCandidateRow> candidates(UUID siteId, LocalDate workDate, String window, String rawWindow,
                                             int bufferMin) {
        return mapper.candidates(siteId, workDate, window, rawWindow, bufferMin);
    }

    public List<PumpModelRow> models() {
        return mapper.listModels();
    }

    public PumpModelRow model(UUID id) {
        PumpModelRow model = mapper.modelById(id);
        if (model == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        return model;
    }

    public List<Map<String, Object>> calendar(UUID pumpId, String range) {
        get(pumpId);
        return mapper.calendar(pumpId, range);
    }

    public int countAvailableOnDay(String dayRange, UUID modelId) {
        return mapper.countAvailableOnDay(dayRange, modelId);
    }

    public MaintenanceOrderRow createMaintenance(MaintenanceOrderRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        row.setStatus(row.getStatus() == null ? "OPEN" : row.getStatus());
        mapper.insertMaintenance(row);
        auditWriter.ok("pump.maintenance.create", "maintenance_order", row.getId().toString());
        return row;
    }

    public MaintenanceOrderRow updateMaintenance(MaintenanceOrderRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.updateMaintenance(row);
        if (affected != 1) {
            if (mapper.maintenanceById(row.getId()) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        auditWriter.ok("pump.maintenance.update", "maintenance_order", row.getId().toString());
        return row;
    }

    public MaintenanceOrderRow maintenance(UUID id) {
        MaintenanceOrderRow row = mapper.maintenanceById(id);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        return row;
    }

    public List<MaintenanceOrderRow> maintenanceList(UUID pumpId, String status, int page, int size) {
        return mapper.searchMaintenance(pumpId, status, size, (page - 1) * size);
    }

    /** 該泵車除指定工單外是否還有未結（OPEN）維修。 */
    public int countOtherOpenMaintenance(UUID pumpId, UUID excludeId) {
        return mapper.countOtherOpenMaintenance(pumpId, excludeId);
    }
}
