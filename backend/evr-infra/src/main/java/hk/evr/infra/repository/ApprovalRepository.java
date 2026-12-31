package hk.evr.infra.repository;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import hk.evr.infra.mapper.ApprovalMapper;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/** 审批轮次仓储（派工提交 / 审核 / 驳回 / 重提）。 */
@Repository
public class ApprovalRepository {

    private final ApprovalMapper mapper;

    public ApprovalRepository(ApprovalMapper mapper) {
        this.mapper = mapper;
    }

    public ApprovalInstanceRow latest(UUID orderId) {
        return mapper.latest(orderId);
    }

    public ApprovalInstanceRow requireSubmitted(UUID orderId) {
        ApprovalInstanceRow row = mapper.latest(orderId);
        if (row == null || !"SUBMITTED".equals(row.getStatus())) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "round",
                    "當前沒有待審核的派工輪次");
        }
        return row;
    }

    public int maxRound(UUID orderId) {
        return mapper.maxRound(orderId);
    }

    /** 提交新一輪；revisionSum 存的是派工指紋（64 位），用於 T17a 判「有無實質變更」。 */
    public ApprovalInstanceRow submit(UUID orderId, long fingerprint, UUID actor, String changeSummary) {
        ApprovalInstanceRow row = new ApprovalInstanceRow();
        row.setId(UuidV7.generate());
        row.setOrderId(orderId);
        row.setRoundNo(mapper.maxRound(orderId) + 1);
        row.setStatus("SUBMITTED");
        row.setRevisionSum(fingerprint);
        row.setSubmittedBy(actor);
        row.setChangeSummary(changeSummary);
        mapper.insert(row);
        return row;
    }

    public void approve(UUID orderId, int roundNo, UUID actor) {
        if (mapper.complete(orderId, roundNo, "APPROVED", null, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "round", "該輪次已被處理");
        }
    }

    /** T17 部門駁回：關閉本輪（可能已 T10 通過，不能只匹配 SUBMITTED）。 */
    public void rejectRound(UUID orderId, int roundNo, String reason, UUID actor) {
        if (mapper.closeRound(orderId, roundNo, "REJECTED", reason, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "round", "該輪次已被處理");
        }
    }

    /** 取消订单：作廢當前待審輪次。 */
    public void voidSubmitted(UUID orderId, UUID actor) {
        mapper.voidSubmitted(orderId, actor);
    }

    public void reject(UUID orderId, int roundNo, String reason, UUID actor) {
        if (mapper.complete(orderId, roundNo, "REJECTED", reason, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "round", "該輪次已被處理");
        }
    }
}
