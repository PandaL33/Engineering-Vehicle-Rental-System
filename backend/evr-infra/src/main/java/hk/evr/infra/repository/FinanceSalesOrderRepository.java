package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.FinanceSalesOrderLineRow;
import hk.evr.infra.db.entity.FinanceSalesOrderRow;
import hk.evr.infra.mapper.FinanceSalesOrderMapper;
import hk.evr.infra.mapper.NumberSequenceMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** 财务销售订单仓储（单头 + 行 + 编号）。 */
@Repository
public class FinanceSalesOrderRepository {

    private static final ZoneId HK = ZoneId.of("Asia/Hong_Kong");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final FinanceSalesOrderMapper mapper;
    private final NumberSequenceMapper sequenceMapper;
    private final AuditWriter auditWriter;

    public FinanceSalesOrderRepository(FinanceSalesOrderMapper mapper, NumberSequenceMapper sequenceMapper,
                                       AuditWriter auditWriter) {
        this.mapper = mapper;
        this.sequenceMapper = sequenceMapper;
        this.auditWriter = auditWriter;
    }

    public FinanceSalesOrderRow get(UUID id) {
        FinanceSalesOrderRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("finso.read", "finance_sales_order", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public FinanceSalesOrderRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<FinanceSalesOrderRow> search(String status, UUID orderId, int page, int size) {
        return mapper.search(status, orderId, size, (page - 1) * size);
    }

    public long count(String status, UUID orderId) {
        return mapper.count(status, orderId);
    }

    public String nextSoNo() {
        String period = LocalDate.now(HK).format(MONTH);
        int seq = sequenceMapper.next("FIN_SO", period, "SO" + period + "-");
        return String.format("SO%s-%04d", period, seq);
    }

    public FinanceSalesOrderRow create(FinanceSalesOrderRow row, List<FinanceSalesOrderLineRow> lines) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        mapper.insert(row);
        int lineNo = 1;
        for (FinanceSalesOrderLineRow line : lines) {
            line.setId(UuidV7.generate());
            line.setFinanceSoId(row.getId());
            line.setLineNo(lineNo++);
            line.setVersion(0);
            mapper.insertLine(line);
        }
        auditWriter.ok("finso.create", "finance_sales_order", row.getId().toString());
        return row;
    }

    public List<FinanceSalesOrderLineRow> lines(UUID financeSoId) {
        return mapper.lines(financeSoId);
    }

    public void updateStatus(UUID id, String from, String to, UUID actor) {
        if (mapper.updateStatus(id, from, to, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "financeSo",
                    "銷售訂單狀態已變更（期望 " + from + "），請刷新");
        }
    }

    public void markApproved(UUID id, UUID actor) {
        if (mapper.markApproved(id, actor) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    public void markRejected(UUID id, UUID actor) {
        if (mapper.markRejected(id, actor) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    public int countActiveByQuotation(UUID quotationId) {
        return mapper.countActiveByQuotation(quotationId);
    }

    public FinanceSalesOrderRow latestByOrder(UUID orderId) {
        return mapper.latestByOrder(orderId);
    }
}
