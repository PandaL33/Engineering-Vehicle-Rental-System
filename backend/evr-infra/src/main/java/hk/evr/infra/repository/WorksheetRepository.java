package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.domain.worksheet.WorksheetStatus;
import hk.evr.infra.db.entity.MobileTaskRow;
import hk.evr.infra.db.entity.WorksheetCopyRow;
import hk.evr.infra.db.entity.WorksheetMaterialRow;
import hk.evr.infra.db.entity.WorksheetRow;
import hk.evr.infra.mapper.NumberSequenceMapper;
import hk.evr.infra.mapper.WorksheetMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** 施工單聚合仓储（主表 + 材料行 + 联次 + 编号）。 */
@Repository
public class WorksheetRepository {

    private static final ZoneId HK = ZoneId.of("Asia/Hong_Kong");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final WorksheetMapper mapper;
    private final NumberSequenceMapper sequenceMapper;
    private final AuditWriter auditWriter;

    public WorksheetRepository(WorksheetMapper mapper, NumberSequenceMapper sequenceMapper,
                               AuditWriter auditWriter) {
        this.mapper = mapper;
        this.sequenceMapper = sequenceMapper;
        this.auditWriter = auditWriter;
    }

    public WorksheetRow get(UUID id) {
        WorksheetRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("worksheet.read", "worksheet", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public WorksheetRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<WorksheetRow> search(String status, UUID orderId, int page, int size) {
        return mapper.search(status, orderId, size, (page - 1) * size);
    }

    public long count(String status, UUID orderId) {
        return mapper.count(status, orderId);
    }

    public String nextSheetNo() {
        String period = LocalDate.now(HK).format(MONTH);
        int seq = sequenceMapper.next("WORKSHEET", period, "WS" + period + "-");
        return String.format("WS%s-%04d", period, seq);
    }

    public WorksheetRow create(WorksheetRow row) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setReviewStatus(WorksheetStatus.DRAFT);
        row.setIsAdjusted(false);
        mapper.insert(row);
        createCopies(row.getId(), row.getCreatedBy());
        return row;
    }

    private void createCopies(UUID worksheetId, UUID actor) {
        for (String color : WorksheetStatus.COPY_COLORS) {
            mapper.insertCopy(UuidV7.generate(), worksheetId, color, actor);
        }
    }

    public WorksheetRow updateDraft(WorksheetRow row) {
        if (mapper.updateDraft(row) != 1) {
            if (mapper.selectRawById(row.getId()) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "worksheet",
                    "施工單已提交或已被他人修改，請刷新後重試");
        }
        return row;
    }

    /** 提交审核：CAS（DRAFT/REJECTED + version）；冲突时区分"已提交"与"版本已变"。 */
    public void submit(UUID id, UUID actor, UUID clientRequestId, int version) {
        if (mapper.submit(id, actor, clientRequestId, version) != 1) {
            WorksheetRow current = mapper.selectRawById(id);
            if (current == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            if (WorksheetStatus.PENDING.equals(current.getReviewStatus())
                    || WorksheetStatus.APPROVED.equals(current.getReviewStatus())) {
                return;
            }
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
    }

    public void replaceMaterials(UUID worksheetId, List<WorksheetMaterialRow> rows) {
        mapper.deleteMaterials(worksheetId);
        for (WorksheetMaterialRow row : rows) {
            row.setId(UuidV7.generate());
            row.setWorksheetId(worksheetId);
            mapper.insertMaterial(row);
        }
    }

    public List<WorksheetMaterialRow> materials(UUID worksheetId) {
        return mapper.materials(worksheetId);
    }

    public void attachPhoto(UUID worksheetId, UUID fileId, String copyColor, UUID actor) {
        mapper.upsertCopyFile(UuidV7.generate(), worksheetId, copyColor, fileId, actor);
    }

    public List<WorksheetCopyRow> copies(UUID worksheetId) {
        return mapper.copies(worksheetId);
    }

    public void markApproved(UUID id, UUID actor) {
        if (mapper.markApproved(id, actor) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    public void markRejected(UUID id, UUID actor, String reason) {
        if (mapper.markRejected(id, actor, reason) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    public void reopen(UUID id, String reason, UUID actor) {
        if (mapper.reopen(id, reason, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "worksheet",
                    "僅審核通過（APPROVED）的施工單可重開");
        }
    }

    public int countByOrder(UUID orderId) {
        return mapper.countByOrder(orderId);
    }

    public int countSubmittedByOrder(UUID orderId) {
        return mapper.countSubmittedByOrder(orderId);
    }

    public int countApprovedByOrder(UUID orderId) {
        return mapper.countApprovedByOrder(orderId);
    }

    public List<WorksheetRow> approvedByOrder(UUID orderId) {
        return mapper.approvedByOrder(orderId);
    }

    public List<WorksheetRow> byOrder(UUID orderId) {
        return mapper.byOrder(orderId);
    }

    public List<MobileTaskRow> myTasks(UUID operatorId, UUID deptId) {
        return mapper.myTasks(operatorId, deptId);
    }

    public WorksheetRow findByClientRequestId(UUID clientRequestId) {
        return mapper.byClientRequestId(clientRequestId);
    }

    public WorksheetRow findByAssignment(UUID assignmentId) {
        return mapper.byAssignment(assignmentId);
    }
}
