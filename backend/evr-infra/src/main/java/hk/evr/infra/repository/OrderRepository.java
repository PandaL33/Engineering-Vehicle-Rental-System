package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.OrderRequirementRow;
import hk.evr.infra.db.entity.OrderStateTransitionRow;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.mapper.NumberSequenceMapper;
import hk.evr.infra.mapper.OrderMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** 订单聚合仓储（订单 + 需求行 + 迁移流水 + 编号）。 */
@Repository
public class OrderRepository {

    private static final ZoneId HK = ZoneId.of("Asia/Hong_Kong");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final OrderMapper mapper;
    private final NumberSequenceMapper sequenceMapper;
    private final AuditWriter auditWriter;

    public OrderRepository(OrderMapper mapper, NumberSequenceMapper sequenceMapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.sequenceMapper = sequenceMapper;
        this.auditWriter = auditWriter;
    }

    public RentalOrderRow get(UUID id) {
        RentalOrderRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("order.read", "rental_order", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public RentalOrderRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<RentalOrderRow> search(String status, UUID customerId, String q, LocalDate dateFrom,
                                       LocalDate dateTo, int page, int size) {
        return mapper.search(status, customerId, q, dateFrom, dateTo, size, (page - 1) * size);
    }

    public long count(String status, UUID customerId, String q, LocalDate dateFrom, LocalDate dateTo) {
        return mapper.count(status, customerId, q, dateFrom, dateTo);
    }

    /** 订单号：RM + 年月 + 4 位流水（A-17），取号与插入同一事务。 */
    public String nextOrderNo() {
        String period = LocalDate.now(HK).format(MONTH);
        int seq = sequenceMapper.next("ORDER", period, "RM" + period + "-");
        return String.format("RM%s-%04d", period, seq);
    }

    public RentalOrderRow create(RentalOrderRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        mapper.insert(row);
        auditWriter.ok("order.create", "rental_order", row.getId().toString());
        return row;
    }

    public RentalOrderRow update(RentalOrderRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.update(row);
        if (affected != 1) {
            if (mapper.selectRawById(row.getId()) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        return row;
    }

    /** 状态 CAS；0 行说明并发改了状态或版本。 */
    public void updateStatus(UUID id, String from, String to, UUID ownerDeptId, UUID actor, int version) {
        if (mapper.updateStatus(id, from, to, ownerDeptId, actor, version) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    public void cancel(UUID id, String from, String reason, String actorName, UUID actor, int version) {
        if (mapper.cancel(id, from, reason, actorName, actor, version) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    /** T17a 重提：reroute_count + 1（與 approval_instance.round_no 同步遞增）。 */
    public void incrementReroute(UUID id, UUID actor) {
        mapper.incrementReroute(id, actor);
    }

    /** X-06：整張訂單最早作業開始（不含已取消需求行）。 */
    public java.time.OffsetDateTime earliestWindowStart(UUID orderId) {
        return mapper.earliestWindowStart(orderId);
    }

    public List<OrderRequirementRow> requirements(UUID orderId) {
        get(orderId);
        return mapper.requirements(orderId);
    }

    public OrderRequirementRow requirementScoped(UUID id) {
        OrderRequirementRow row = mapper.requirementScopedById(id);
        if (row == null) {
            if (mapper.requirementRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public OrderRequirementRow requirementRaw(UUID id) {
        return mapper.requirementRawById(id);
    }

    public OrderRequirementRow addRequirement(OrderRequirementRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        row.setStatus(row.getStatus() == null ? "PENDING" : row.getStatus());
        mapper.insertRequirement(row);
        return row;
    }

    public OrderRequirementRow updateRequirement(OrderRequirementRow row, UUID actor) {
        row.setUpdatedBy(actor);
        if (mapper.updateRequirement(row) != 1) {
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        return row;
    }

    public void updateRequirementStatus(UUID id, String from, String to) {
        mapper.updateRequirementStatus(id, from, to);
    }

    public List<OrderStateTransitionRow> transitions(UUID orderId) {
        get(orderId);
        return mapper.transitions(orderId);
    }

    public void addTransition(UUID orderId, String from, String to, String action, UUID actor,
                              String actorDept, String reason, String payloadJson, String requestId) {
        OrderStateTransitionRow row = new OrderStateTransitionRow();
        row.setId(UuidV7.generate());
        row.setOrderId(orderId);
        row.setFromStatus(from);
        row.setToStatus(to);
        row.setActionCode(action);
        row.setActorId(actor);
        row.setActorDept(actorDept);
        row.setReason(reason);
        row.setPayload(payloadJson == null ? "{}" : payloadJson);
        row.setRequestId(requestId);
        mapper.insertTransition(row);
    }

    public int countActiveRequirements(UUID orderId) {
        return mapper.countActiveRequirements(orderId);
    }

    public int countPendingRequirements(UUID orderId) {
        return mapper.countPendingRequirements(orderId);
    }
}
