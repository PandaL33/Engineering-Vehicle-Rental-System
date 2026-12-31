package hk.evr.infra.repository;

import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.domain.workflow.ApprovalCounts;
import hk.evr.infra.db.entity.ApprovalInstanceRow;
import hk.evr.infra.mapper.ApprovalMapper;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/** 审批实例仓储（§3.8 / §6.2：M-10 幂等、R-2 在途、NC-01 恢复）。 */
@Repository
public class ApprovalInstanceRepository {

    private final ApprovalMapper mapper;

    public ApprovalInstanceRepository(ApprovalMapper mapper) {
        this.mapper = mapper;
    }

    /** R-2：在途 = PENDING ∪ ESCALATED。 */
    public ApprovalInstanceRow findInFlight(String objectType, UUID objectId, String flowCode, String nodeCode) {
        return mapper.findInFlight(objectType, objectId, flowCode, nodeCode);
    }

    public ApprovalInstanceRow requireInFlight(String objectType, UUID objectId, String flowCode, String nodeCode) {
        ApprovalInstanceRow row = findInFlight(objectType, objectId, flowCode, nodeCode);
        if (row == null) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "approval",
                    "當前沒有待處理的審批實例（" + nodeCode + "），請刷新後重試");
        }
        return row;
    }

    public ApprovalInstanceRow selectForUpdate(UUID id) {
        ApprovalInstanceRow row = mapper.selectForUpdate(id);
        if (row == null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        return row;
    }

    public ApprovalInstanceRow findById(UUID id) {
        return mapper.selectById(id);
    }

    public ApprovalInstanceRow latestByOrder(UUID orderId) {
        return mapper.latestByOrder(orderId);
    }

    public ApprovalInstanceRow latestByOrderAndNode(UUID orderId, String nodeCode) {
        return mapper.latestByOrderAndNode(orderId, nodeCode);
    }

    public boolean hasInFlight(UUID orderId) {
        return mapper.countInFlightByOrder(orderId) > 0;
    }

    public int maxRoundByOrder(UUID orderId) {
        return mapper.maxRoundByOrder(orderId);
    }

    /** 单据对象维度轮次（AP-7～AP-10）。 */
    public int maxRoundByObject(String objectType, UUID objectId, String nodeCode) {
        return mapper.maxRoundByObject(objectType, objectId, nodeCode);
    }

    /**
     * M-10 幂等建实例：先查在途，命中即返回既有实例；并发撞唯一键时回查一次，
     * 仍无在途实例说明是「同对象+同节点+同轮次」的重复提交 → 409 而不是 500。
     */
    public ApprovalInstanceRow open(ApprovalInstanceRow row) {
        ApprovalInstanceRow existing = findInFlight(row.getObjectType(), row.getObjectId(), row.getFlowCode(),
                row.getNodeCode());
        if (existing != null) {
            return existing;
        }
        if (row.getId() == null) {
            row.setId(UuidV7.generate());
        }
        if (row.getRepairCount() == null) {
            row.setRepairCount(0);
        }
        try {
            mapper.insert(row);
            return row;
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            ApprovalInstanceRow raced = findInFlight(row.getObjectType(), row.getObjectId(), row.getFlowCode(),
                    row.getNodeCode());
            if (raced != null) {
                return raced;
            }
            throw BizException.of(ErrorCode.BIZ_409_INSTANCE_ALREADY_OPEN, "approval",
                    "該審批對象已有在途或同輪次實例（可能由他人提交），請刷新後重試");
        }
    }

    public void close(UUID id, String status, String reason, UUID actor) {
        if (mapper.close(id, status, reason, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_INSTANCE_CLOSED, "approval",
                    "審批實例已關閉或狀態已變更，請刷新");
        }
    }

    public void escalate(UUID id, String reason, UUID actor) {
        if (mapper.escalate(id, reason, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "approval",
                    "審批實例不在 PENDING，無法升級");
        }
    }

    public void reopen(UUID id) {
        if (mapper.reopen(id) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_INSTANCE_NOT_ESCALATED, "approval",
                    "僅升級（ESCALATED）狀態的實例可恢復");
        }
    }

    public void bumpRepairCount(UUID id) {
        mapper.bumpRepairCount(id);
    }

    public int cancelInFlight(UUID orderId, String reason, UUID actor) {
        return mapper.cancelInFlightByOrder(orderId, reason, actor);
    }

    public static ApprovalCounts counts(hk.evr.infra.db.entity.ApprovalCountsRow row, int expected) {
        return new ApprovalCounts(row.getApproved(), row.getAlive(), row.getExpired(), row.getTotal(), expected);
    }
}
