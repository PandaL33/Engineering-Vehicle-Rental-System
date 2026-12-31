package hk.evr.app.service;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.infra.db.entity.SiteBlacklistRow;
import hk.evr.infra.db.entity.SiteRow;
import hk.evr.infra.repository.CustomerRepository;
import hk.evr.infra.repository.PumpRepository;
import hk.evr.infra.repository.SequenceRepository;
import hk.evr.infra.repository.SiteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** 地盤档案与機手黑名单（F-801/F-802/F-803）。 */
@Service
public class SiteService {

    private final SiteRepository siteRepository;
    private final CustomerRepository customerRepository;
    private final PumpRepository pumpRepository;
    private final SequenceRepository sequenceRepository;

    public SiteService(SiteRepository siteRepository, CustomerRepository customerRepository,
                       PumpRepository pumpRepository, SequenceRepository sequenceRepository) {
        this.siteRepository = siteRepository;
        this.customerRepository = customerRepository;
        this.pumpRepository = pumpRepository;
        this.sequenceRepository = sequenceRepository;
    }

    public List<MasterDataDtos.SiteView> list(UUID customerId, String q, int page, int size) {
        return siteRepository.search(customerId, q, page, size).stream().map(this::toView)
                .collect(Collectors.toList());
    }

    public long count(UUID customerId, String q) {
        return siteRepository.count(customerId, q);
    }

    public MasterDataDtos.SiteView get(UUID id) {
        return toView(siteRepository.get(id));
    }

    @Transactional
    public MasterDataDtos.SiteView create(MasterDataDtos.SiteCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        UUID customerId = UUID.fromString(req.getCustomerId());
        customerRepository.get(customerId);

        SiteRow row = new SiteRow();
        int seq = sequenceRepository.next("SITE", String.valueOf(LocalDate.now().getYear()), "ST-");
        row.setSiteNo(String.format("ST-%04d", seq));
        row.setName(req.getName());
        row.setCustomerId(customerId);
        row.setAddress(req.getAddress());
        row.setGeoLat(req.getGeoLat());
        row.setGeoLng(req.getGeoLng());
        row.setSupervisorName(req.getSupervisorName());
        row.setSupervisorPhone(req.getSupervisorPhone());
        row.setAccessFrom(req.getAccessFrom());
        row.setAccessTo(req.getAccessTo());
        row.setRequiresInspection(req.getRequiresInspection());
        if (req.getSpecifiedPumpModelId() != null) {
            UUID modelId = UUID.fromString(req.getSpecifiedPumpModelId());
            pumpRepository.model(modelId);
            row.setSpecifiedPumpModelId(modelId);
        }
        row.setMaxFootprintL(req.getMaxFootprintL());
        row.setMaxFootprintW(req.getMaxFootprintW());
        row.setMaxChassisHeight(req.getMaxChassisHeight());
        row.setDefaultHoseWorkers(req.getDefaultHoseWorkers());
        row.setZone(req.getZone());
        row.setDeptId(ctx.deptId());
        return toView(siteRepository.create(row, ctx.userId()));
    }

    @Transactional
    public MasterDataDtos.SiteView update(UUID id, MasterDataDtos.SiteUpdate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        SiteRow row = siteRepository.get(id);
        row.setName(req.getName());
        row.setAddress(req.getAddress());
        row.setSupervisorName(req.getSupervisorName());
        row.setSupervisorPhone(req.getSupervisorPhone());
        row.setAccessFrom(req.getAccessFrom());
        row.setAccessTo(req.getAccessTo());
        if (req.getRequiresInspection() != null) {
            row.setRequiresInspection(req.getRequiresInspection());
        }
        if (req.getSpecifiedPumpModelId() != null) {
            UUID modelId = UUID.fromString(req.getSpecifiedPumpModelId());
            pumpRepository.model(modelId);
            row.setSpecifiedPumpModelId(modelId);
        }
        row.setMaxFootprintL(req.getMaxFootprintL());
        row.setMaxFootprintW(req.getMaxFootprintW());
        row.setMaxChassisHeight(req.getMaxChassisHeight());
        if (req.getDefaultHoseWorkers() != null) {
            row.setDefaultHoseWorkers(req.getDefaultHoseWorkers());
        }
        row.setZone(req.getZone());
        if (req.getVersion() != null) {
            row.setVersion(req.getVersion());
        }
        return toView(siteRepository.update(row, ctx.userId()));
    }

    public List<MasterDataDtos.BlacklistView> blacklist(UUID siteId) {
        return siteRepository.blacklist(siteId).stream().map(b -> {
            MasterDataDtos.BlacklistView v = new MasterDataDtos.BlacklistView();
            v.setId(b.getId());
            v.setSiteId(b.getSiteId());
            v.setOperatorId(b.getOperatorId());
            v.setReason(b.getReason());
            v.setAddedAt(b.getAddedAt());
            return v;
        }).collect(Collectors.toList());
    }

    @Transactional
    public MasterDataDtos.BlacklistView addBlacklist(UUID siteId, MasterDataDtos.BlacklistCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        siteRepository.get(siteId);
        SiteBlacklistRow row = siteRepository.addBlacklist(siteId, UUID.fromString(req.getOperatorId()),
                req.getReason(), ctx.userId());
        MasterDataDtos.BlacklistView v = new MasterDataDtos.BlacklistView();
        v.setId(row.getId());
        v.setSiteId(siteId);
        v.setOperatorId(row.getOperatorId());
        v.setReason(row.getReason());
        v.setAddedAt(row.getAddedAt());
        return v;
    }

    @Transactional
    public void releaseBlacklist(UUID siteId, UUID blacklistId) {
        ScopeContext ctx = ScopeContextHolder.require();
        siteRepository.get(siteId);
        siteRepository.releaseBlacklist(siteId, blacklistId, ctx.userId());
    }

    public SiteRow requireVisible(UUID id) {
        SiteRow row = siteRepository.get(id);
        if (row.getDeletedAt() != null) {
            throw new BizException(ErrorCode.BIZ_404_NOT_FOUND);
        }
        return row;
    }

    private MasterDataDtos.SiteView toView(SiteRow row) {
        MasterDataDtos.SiteView v = new MasterDataDtos.SiteView();
        v.setId(row.getId());
        v.setSiteNo(row.getSiteNo());
        v.setName(row.getName());
        v.setCustomerId(row.getCustomerId());
        v.setAddress(row.getAddress());
        v.setGeoLat(row.getGeoLat());
        v.setGeoLng(row.getGeoLng());
        v.setSupervisorName(row.getSupervisorName());
        v.setSupervisorPhone(row.getSupervisorPhone());
        v.setAccessFrom(row.getAccessFrom());
        v.setAccessTo(row.getAccessTo());
        v.setRequiresInspection(row.getRequiresInspection());
        v.setSpecifiedPumpModelId(row.getSpecifiedPumpModelId());
        v.setMaxFootprintL(row.getMaxFootprintL());
        v.setMaxFootprintW(row.getMaxFootprintW());
        v.setMaxChassisHeight(row.getMaxChassisHeight());
        v.setDefaultHoseWorkers(row.getDefaultHoseWorkers());
        v.setZone(row.getZone());
        v.setVersion(row.getVersion());
        return v;
    }
}
