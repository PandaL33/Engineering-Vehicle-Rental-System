package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.InvoiceLineRow;
import hk.evr.infra.db.entity.InvoiceRow;
import hk.evr.infra.db.entity.InvoiceSignatureRow;
import hk.evr.infra.mapper.InvoiceMapper;
import hk.evr.infra.mapper.NumberSequenceMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** Invoice 仓储（单头 + 行 + 签名 + 连续取号）。 */
@Repository
public class InvoiceRepository {

    private static final ZoneId HK = ZoneId.of("Asia/Hong_Kong");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final InvoiceMapper mapper;
    private final NumberSequenceMapper sequenceMapper;
    private final AuditWriter auditWriter;

    public InvoiceRepository(InvoiceMapper mapper, NumberSequenceMapper sequenceMapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.sequenceMapper = sequenceMapper;
        this.auditWriter = auditWriter;
    }

    public InvoiceRow get(UUID id) {
        InvoiceRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("invoice.read", "invoice", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    public InvoiceRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<InvoiceRow> search(String status, UUID orderId, int page, int size) {
        return mapper.search(status, orderId, size, (page - 1) * size);
    }

    public long count(String status, UUID orderId) {
        return mapper.count(status, orderId);
    }

    public InvoiceRow create(InvoiceRow row, List<InvoiceLineRow> lines) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        mapper.insert(row);
        int lineNo = 1;
        for (InvoiceLineRow line : lines) {
            line.setId(UuidV7.generate());
            line.setInvoiceId(row.getId());
            line.setLineNo(lineNo++);
            line.setVersion(0);
            mapper.insertLine(line);
        }
        auditWriter.ok("invoice.create", "invoice", row.getId().toString());
        return row;
    }

    public List<InvoiceLineRow> lines(UUID invoiceId) {
        return mapper.lines(invoiceId);
    }

    public void addSignature(InvoiceSignatureRow row) {
        row.setId(UuidV7.generate());
        mapper.insertSignature(row);
    }

    public List<InvoiceSignatureRow> signatures(UUID invoiceId) {
        return mapper.signatures(invoiceId);
    }

    public InvoiceSignatureRow signatureOfVersion(UUID invoiceId, int version) {
        return mapper.signatureOfVersion(invoiceId, version);
    }

    public void updateStatus(UUID id, String from, String to, UUID actor, int version) {
        if (mapper.updateStatus(id, from, to, actor, version) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "invoice",
                    "發票狀態已變更（期望 " + from + "），請刷新");
        }
    }

    public void voidInvoice(UUID id, String from, String reason, UUID actor) {
        if (mapper.voidInvoice(id, from, reason, actor) != 1) {
            throw BizException.of(ErrorCode.BIZ_409_STATE_CONFLICT, "invoice",
                    "僅草稿或已開立的發票可作廢，請刷新");
        }
    }

    public int countActiveByFinanceSo(UUID financeSoId) {
        return mapper.countActiveByFinanceSo(financeSoId);
    }

    public List<InvoiceRow> activeByOrder(UUID orderId) {
        return mapper.activeByOrder(orderId);
    }

    /** 审批通过取号：INV-yyyyMM-0001，序列连续（作废不清号）。 */
    public IssuedNumber allocateNumber() {
        String period = LocalDate.now(HK).format(MONTH);
        int seq = sequenceMapper.next("INVOICE", period, "INV" + period + "-");
        return new IssuedNumber(String.format("INV%s-%04d", period, seq), seq);
    }

    public boolean issue(UUID id, IssuedNumber number, UUID actor) {
        return mapper.issue(id, number.invoiceNo(), number.seq(), actor) == 1;
    }

    public void markRejected(UUID id, UUID actor) {
        if (mapper.markRejected(id, actor) != 1) {
            throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);
        }
    }

    /** 已分配的发票号（号码 + 顺序号，两者同源）。 */
    public static final class IssuedNumber {

        private final String invoiceNo;
        private final int seq;

        IssuedNumber(String invoiceNo, int seq) {
            this.invoiceNo = invoiceNo;
            this.seq = seq;
        }

        public String invoiceNo() {
            return invoiceNo;
        }

        public int seq() {
            return seq;
        }
    }
}
