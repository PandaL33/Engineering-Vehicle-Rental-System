package hk.evr.infra.repository;

import hk.evr.common.audit.AuditWriter;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.CustomerRow;
import hk.evr.infra.mapper.CustomerMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** 客户档案仓储（唯一使用 CustomerMapper 的地方）。 */
@Repository
public class CustomerRepository {

    private final CustomerMapper mapper;
    private final AuditWriter auditWriter;

    public CustomerRepository(CustomerMapper mapper, AuditWriter auditWriter) {
        this.mapper = mapper;
        this.auditWriter = auditWriter;
    }

    public CustomerRow get(UUID id) {
        CustomerRow row = mapper.selectScopedById(id);
        if (row == null) {
            if (mapper.selectRawById(id) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            auditWriter.denied("customer.read", "customer", id.toString());
            throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
        }
        return row;
    }

    /** 订单录入时按客户建档要求回查（仍需客户可见）。 */
    public CustomerRow findRaw(UUID id) {
        return mapper.selectRawById(id);
    }

    public List<CustomerRow> search(String q, String sapCode, int page, int size) {
        return mapper.search(q, sapCode, size, (page - 1) * size);
    }

    public long count(String q, String sapCode) {
        return mapper.count(q, sapCode);
    }

    public List<CustomerRow> duplicates(String name, String phone) {
        return mapper.findDuplicates(name, phone);
    }

    public CustomerRow create(CustomerRow row, UUID actor) {
        row.setId(UuidV7.generate());
        row.setVersion(0);
        row.setCreatedBy(actor);
        row.setUpdatedBy(actor);
        row.setStatus(row.getStatus() == null ? "ACTIVE" : row.getStatus());
        row.setCreditStatus(row.getCreditStatus() == null ? "NORMAL" : row.getCreditStatus());
        row.setCurrency(row.getCurrency() == null ? "HKD" : row.getCurrency());
        row.setPaymentTermDays(row.getPaymentTermDays() == null ? 30 : row.getPaymentTermDays());
        mapper.insert(row);
        auditWriter.ok("customer.create", "customer", row.getId().toString());
        return row;
    }

    public CustomerRow update(CustomerRow row, UUID actor) {
        row.setUpdatedBy(actor);
        int affected = mapper.update(row);
        if (affected != 1) {
            if (mapper.selectRawById(row.getId()) == null) {
                throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
            }
            throw new BizException(ErrorCode.BIZ_409_OPTIMISTIC_LOCK);
        }
        auditWriter.ok("customer.update", "customer", row.getId().toString());
        return row;
    }

    public List<CustomerRow> searchForRead(String q) {
        return search(q, null, 1, 20);
    }

    /** 读权限自检：供服务层在无结果时区分 403/404。 */
    public void assertReadable(UUID id) {
        get(id);
    }

    public String permRead() {
        return PermCode.CUSTOMER_READ;
    }
}
