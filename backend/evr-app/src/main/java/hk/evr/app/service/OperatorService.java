package hk.evr.app.service;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.infra.db.entity.OperatorLicenseRow;
import hk.evr.infra.db.entity.OperatorRow;
import hk.evr.infra.repository.OperatorRepository;
import hk.evr.infra.repository.SequenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** 機手档案（F-701/F-702）。 */
@Service
public class OperatorService {

    private final OperatorRepository operatorRepository;
    private final SequenceRepository sequenceRepository;

    public OperatorService(OperatorRepository operatorRepository, SequenceRepository sequenceRepository) {
        this.operatorRepository = operatorRepository;
        this.sequenceRepository = sequenceRepository;
    }

    public List<MasterDataDtos.OperatorView> list(String q, String level, String status, int page, int size) {
        return operatorRepository.search(q, level, status, page, size).stream()
                .map(row -> toView(row, false)).collect(Collectors.toList());
    }

    public long count(String q, String level, String status) {
        return operatorRepository.count(q, level, status);
    }

    public MasterDataDtos.OperatorView get(UUID id) {
        return toView(operatorRepository.get(id), true);
    }

    @Transactional
    public MasterDataDtos.OperatorView create(MasterDataDtos.OperatorCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        OperatorRow row = new OperatorRow();
        int seq = sequenceRepository.next("OPERATOR", String.valueOf(LocalDate.now().getYear()), "OP-");
        row.setOperatorNo(String.format("OP-%03d", seq));
        row.setName(req.getName());
        row.setLevel(req.getLevel());
        row.setPhone(req.getPhone());
        row.setHomeAddress(req.getHomeAddress());
        row.setHomeGeoLat(req.getHomeGeoLat());
        row.setHomeGeoLng(req.getHomeGeoLng());
        row.setEmployment(req.getEmployment());
        row.setVendorName(req.getVendorName());
        row.setStatus("AVAILABLE");
        row.setDeptId(ctx.deptId());
        return toView(operatorRepository.create(row, ctx.userId()), false);
    }

    @Transactional
    public MasterDataDtos.OperatorView update(UUID id, MasterDataDtos.OperatorUpdate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        OperatorRow row = operatorRepository.get(id);
        row.setName(req.getName());
        row.setLevel(req.getLevel());
        row.setPhone(req.getPhone());
        row.setHomeAddress(req.getHomeAddress());
        row.setHomeGeoLat(req.getHomeGeoLat());
        row.setHomeGeoLng(req.getHomeGeoLng());
        if (req.getEmployment() != null) {
            row.setEmployment(req.getEmployment());
        }
        row.setVendorName(req.getVendorName());
        if (req.getStatus() != null) {
            row.setStatus(req.getStatus());
        }
        if (req.getVersion() != null) {
            row.setVersion(req.getVersion());
        }
        return toView(operatorRepository.update(row, ctx.userId()), false);
    }

    @Transactional
    public MasterDataDtos.LicenseView addLicense(UUID operatorId, MasterDataDtos.LicenseCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        OperatorLicenseRow row = new OperatorLicenseRow();
        row.setLicenseType(req.getLicenseType());
        row.setLicenseNo(req.getLicenseNo());
        row.setValidFrom(req.getValidFrom());
        row.setValidTo(req.getValidTo());
        row.setVerified(req.getVerified());
        return toLicenseView(operatorRepository.addLicense(operatorId, row, ctx.userId()));
    }

    private MasterDataDtos.OperatorView toView(OperatorRow row, boolean withLicenses) {
        MasterDataDtos.OperatorView v = new MasterDataDtos.OperatorView();
        v.setId(row.getId());
        v.setOperatorNo(row.getOperatorNo());
        v.setName(row.getName());
        v.setLevel(row.getLevel());
        v.setPhone(row.getPhone());
        v.setStatus(row.getStatus());
        v.setEmployment(row.getEmployment());
        v.setVendorName(row.getVendorName());
        v.setHomeGeoLat(row.getHomeGeoLat());
        v.setHomeGeoLng(row.getHomeGeoLng());
        v.setVersion(row.getVersion());
        if (withLicenses) {
            v.setLicenses(operatorRepository.licenses(row.getId()).stream().map(this::toLicenseView)
                    .collect(Collectors.toList()));
        }
        return v;
    }

    private MasterDataDtos.LicenseView toLicenseView(OperatorLicenseRow row) {
        MasterDataDtos.LicenseView v = new MasterDataDtos.LicenseView();
        v.setId(row.getId());
        v.setLicenseType(row.getLicenseType());
        v.setLicenseNo(row.getLicenseNo());
        v.setValidFrom(row.getValidFrom());
        v.setValidTo(row.getValidTo());
        v.setVerified(row.getVerified());
        return v;
    }
}
