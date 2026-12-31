package hk.evr.app.service;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.infra.db.entity.CustomerRow;
import hk.evr.infra.repository.CustomerRepository;
import hk.evr.infra.repository.SequenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** 客户档案（F-101/F-102）：建檔查重只提示不阻断。 */
@Service
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final SequenceRepository sequenceRepository;

    public CustomerService(CustomerRepository customerRepository, SequenceRepository sequenceRepository) {
        this.customerRepository = customerRepository;
        this.sequenceRepository = sequenceRepository;
    }

    public List<MasterDataDtos.CustomerView> list(String q, int page, int size) {
        return customerRepository.search(q, null, page, size).stream().map(this::toView)
                .collect(Collectors.toList());
    }

    public long count(String q) {
        return customerRepository.count(q, null);
    }

    public MasterDataDtos.CustomerView get(UUID id) {
        return toView(customerRepository.get(id));
    }

    public List<MasterDataDtos.DuplicateHit> duplicates(String name, String phone) {
        if ((name == null || name.isBlank()) && (phone == null || phone.isBlank())) {
            return Collections.emptyList();
        }
        List<MasterDataDtos.DuplicateHit> hits = new ArrayList<>();
        for (CustomerRow row : customerRepository.duplicates(name, phone)) {
            MasterDataDtos.DuplicateHit hit = new MasterDataDtos.DuplicateHit();
            hit.setCustomerId(row.getId());
            hit.setCustomerNo(row.getCustomerNo());
            hit.setName(row.getName());
            hit.setPhone(row.getPhone());
            hit.setReason(name != null && name.equals(row.getName()) ? "同名客戶已存在" : "同電話客戶已存在");
            hits.add(hit);
        }
        return hits;
    }

    @Transactional
    public MasterDataDtos.CustomerView create(MasterDataDtos.CustomerCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        CustomerRow row = new CustomerRow();
        int seq = sequenceRepository.next("CUSTOMER", String.valueOf(LocalDate.now().getYear()), "CUS-");
        row.setCustomerNo(String.format("CUS-%06d", seq));
        row.setName(req.getName());
        row.setNameEn(req.getNameEn());
        row.setSapCode(req.getSapCode());
        row.setContactPerson(req.getContactPerson());
        row.setPhone(req.getPhone());
        row.setBillingAddress(req.getBillingAddress());
        row.setPaymentTermDays(req.getPaymentTermDays());
        row.setCurrency(req.getCurrency());
        row.setCreditStatus(req.getCreditStatus());
        row.setDeptId(ctx.deptId());
        row.setStatus("ACTIVE");
        return toView(customerRepository.create(row, ctx.userId()));
    }

    @Transactional
    public MasterDataDtos.CustomerView update(UUID id, MasterDataDtos.CustomerUpdate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        CustomerRow row = customerRepository.get(id);
        if (req.getName() != null) {
            row.setName(req.getName());
        }
        row.setNameEn(req.getNameEn());
        row.setSapCode(req.getSapCode());
        row.setContactPerson(req.getContactPerson());
        row.setPhone(req.getPhone());
        row.setBillingAddress(req.getBillingAddress());
        if (req.getPaymentTermDays() != null) {
            row.setPaymentTermDays(req.getPaymentTermDays());
        }
        if (req.getCreditStatus() != null) {
            row.setCreditStatus(req.getCreditStatus());
        }
        if (req.getStatus() != null) {
            row.setStatus(req.getStatus());
        }
        if (req.getVersion() != null) {
            row.setVersion(req.getVersion());
        }
        return toView(customerRepository.update(row, ctx.userId()));
    }

    public CustomerRow requireVisible(UUID id) {
        CustomerRow row = customerRepository.get(id);
        if (row.getDeletedAt() != null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        return row;
    }

    private MasterDataDtos.CustomerView toView(CustomerRow row) {
        MasterDataDtos.CustomerView v = new MasterDataDtos.CustomerView();
        v.setId(row.getId());
        v.setCustomerNo(row.getCustomerNo());
        v.setName(row.getName());
        v.setNameEn(row.getNameEn());
        v.setSapCode(row.getSapCode());
        v.setContactPerson(row.getContactPerson());
        v.setPhone(row.getPhone());
        v.setBillingAddress(row.getBillingAddress());
        v.setPaymentTermDays(row.getPaymentTermDays());
        v.setCurrency(row.getCurrency());
        v.setCreditStatus(row.getCreditStatus());
        v.setStatus(row.getStatus());
        v.setDeptId(row.getDeptId());
        v.setCreatedAt(row.getCreatedAt());
        v.setVersion(row.getVersion());
        return v;
    }
}
