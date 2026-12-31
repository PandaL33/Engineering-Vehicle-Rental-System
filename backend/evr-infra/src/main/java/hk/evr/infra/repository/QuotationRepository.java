package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.QuotationLineRow;
import hk.evr.infra.db.entity.QuotationRow;
import hk.evr.infra.mapper.NumberSequenceMapper;
import hk.evr.infra.mapper.QuotationMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** 报价單仓储（单头 + 行 + 编号）。 */
@Repository
public class QuotationRepository {

    private static final ZoneId HK = ZoneId.of("Asia/Hong_Kong");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final QuotationMapper mapper;
    private final NumberSequenceMapper sequenceMapper;
    private final AuditWriter auditWriter;

    public QuotationRepository(QuotationMapper mapper, NumberSequenceMapper sequenceMapper,
                               AuditWriter auditWriter) {
        this.mapper = mapper;
        this.sequenceMapper = sequenceMapper;
        this.auditWriter = auditWriter;
    }

    public QuotationRow get(UUID id) {
        QuotationRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("quotation.read", "quotation", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public QuotationRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<QuotationRow> search(String status, UUID orderId, int page, int size) {
        return mapper.search(status, orderId, size, (page - 1) * size);
    }

    public long count(String status, UUID orderId) {
        return mapper.count(status, orderId);
    }

    public String nextQuoteNo() {
        String period = LocalDate.now(HK).format(MONTH);
        int seq = sequenceMapper.next("QUOTATION", period, "QT" + period + "-");
        return String.format("QT%s-%04d", period, seq);
    }

    public QuotationRow create(QuotationRow row, List<QuotationLineRow> lines) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        mapper.insert(row);
        int lineNo = 1;
        for (QuotationLineRow line : lines) {
            line.setId(UuidV7.generate());
            line.setQuotationId(row.getId());
            line.setLineNo(lineNo++);
            line.setVersion(0);
            mapper.insertLine(line);
        }
        auditWriter.ok("quotation.create", "quotation", row.getId().toString());
        return row;
    }

    public void replaceLines(UUID quotationId, List<QuotationLineRow> lines) {
        mapper.deleteLines(quotationId);
        int lineNo = 1;
        for (QuotationLineRow line : lines) {
            line.setId(UuidV7.generate());
            line.setQuotationId(quotationId);
            line.setLineNo(lineNo++);
            line.setVersion(0);
            mapper.insertLine(line);
        }
    }

    public void updateHeader(QuotationRow row) {
        if (mapper.updateHeader(row) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "quotation",
                    "僅草稿（DRAFT）可編輯，或資料已被他人修改");
        }
    }

    public List<QuotationLineRow> lines(UUID quotationId) {
        return mapper.lines(quotationId);
    }

    public void updateLine(UUID quotationId, UUID lineId, java.math.BigDecimal discount,
                           java.math.BigDecimal amount, UUID actor) {
        if (mapper.updateLine(lineId, quotationId, discount, amount, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "lines", "報價行已變更，請刷新");
        }
    }

    public void updateStatus(UUID id, String from, String to, UUID actor) {
        if (mapper.updateStatus(id, from, to, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "quotation",
                    "報價單狀態已變更（期望 " + from + "），請刷新");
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

    public QuotationRow latestActiveByOrder(UUID orderId) {
        return mapper.latestActiveByOrder(orderId);
    }
}
