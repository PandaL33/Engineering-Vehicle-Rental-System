package hk.evr.app.service;

import hk.evr.app.api.dto.MasterDataDtos;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.domain.dispatch.OccupiedRange;
import hk.evr.infra.db.entity.DepartmentRow;
import hk.evr.infra.db.entity.MaintenanceOrderRow;
import hk.evr.infra.db.entity.PumpModelRow;
import hk.evr.infra.db.entity.PumpRow;
import hk.evr.infra.repository.DepartmentRepository;
import hk.evr.infra.repository.PumpRepository;
import hk.evr.infra.repository.SequenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** 泵車台账与维修（F-601/F-602/F-603/F-1601）。 */
@Service
public class PumpService {

    private static final List<String> ADMIN_STATUSES =
            java.util.Arrays.asList("ACTIVE", "DISABLED", "MAINTENANCE_LOCK");

    private final PumpRepository pumpRepository;
    private final DepartmentRepository departmentRepository;
    private final SequenceRepository sequenceRepository;
    private final BookingService bookingService;

    public PumpService(PumpRepository pumpRepository, DepartmentRepository departmentRepository,
                       SequenceRepository sequenceRepository, BookingService bookingService) {
        this.pumpRepository = pumpRepository;
        this.departmentRepository = departmentRepository;
        this.sequenceRepository = sequenceRepository;
        this.bookingService = bookingService;
    }

    public List<MasterDataDtos.PumpView> list(String q, String adminStatus, UUID modelId, int page, int size) {
        return pumpRepository.search(q, adminStatus, modelId, page, size).stream().map(this::toView)
                .collect(Collectors.toList());
    }

    public long count(String q, String adminStatus, UUID modelId) {
        return pumpRepository.count(q, adminStatus, modelId);
    }

    public MasterDataDtos.PumpView get(UUID id) {
        return toView(pumpRepository.get(id));
    }

    public List<MasterDataDtos.PumpView> models() {
        return pumpRepository.models().stream().map(m -> {
            MasterDataDtos.PumpView v = new MasterDataDtos.PumpView();
            v.setModelId(m.getId());
            v.setModelName(m.getName());
            v.setSizeClass(m.getSizeClass());
            v.setFootprintL(m.getFootprintL());
            v.setFootprintW(m.getFootprintW());
            v.setModelChassisHeight(m.getChassisHeight());
            return v;
        }).collect(Collectors.toList());
    }

    @Transactional
    public MasterDataDtos.PumpView create(MasterDataDtos.PumpCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        PumpModelRow model = pumpRepository.model(UUID.fromString(req.getModelId()));
        PumpRow row = new PumpRow();
        row.setPumpNo(req.getPumpNo());
        row.setModelId(model.getId());
        row.setPlateNo(req.getPlateNo());
        row.setOwnerType(req.getOwnerType());
        row.setSupplierName(req.getSupplierName());
        row.setRentCost(req.getRentCost());
        row.setChassisHeight(req.getChassisHeight());
        row.setOdometer(req.getOdometer());
        row.setInspectionExpiry(req.getInspectionExpiry());
        row.setInsuranceExpiry(req.getInsuranceExpiry());
        row.setAdminStatus("ACTIVE");
        DepartmentRow wh = departmentRepository.findByCode("WH");
        row.setDeptId(wh == null ? ctx.deptId() : wh.getId());
        return toView(pumpRepository.create(row, ctx.userId()));
    }

    @Transactional
    public MasterDataDtos.PumpView update(UUID id, MasterDataDtos.PumpUpdate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        PumpRow row = pumpRepository.get(id);
        row.setPlateNo(req.getPlateNo());
        if (req.getOwnerType() != null) {
            row.setOwnerType(req.getOwnerType());
        }
        row.setSupplierName(req.getSupplierName());
        row.setRentCost(req.getRentCost());
        row.setChassisHeight(req.getChassisHeight());
        row.setInspectionExpiry(req.getInspectionExpiry());
        row.setInsuranceExpiry(req.getInsuranceExpiry());
        row.setOdometer(req.getOdometer());
        if (req.getVersion() != null) {
            row.setVersion(req.getVersion());
        }
        return toView(pumpRepository.update(row, ctx.userId()));
    }

    @Transactional
    public MasterDataDtos.PumpView changeStatus(UUID id, MasterDataDtos.PumpStatusRequest req) {
        ScopeContext ctx = ScopeContextHolder.require();
        if (!ADMIN_STATUSES.contains(req.getTo())) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "to", "狀態須為 ACTIVE/DISABLED/MAINTENANCE_LOCK");
        }
        PumpRow row = pumpRepository.get(id);
        if (!req.getTo().equals(row.getAdminStatus())) {
            pumpRepository.changeAdminStatus(id, row.getAdminStatus(), req.getTo(), req.getReason(), "MANUAL",
                    null, ctx.userId());
        }
        return toView(pumpRepository.get(id));
    }

    public List<Map<String, Object>> statusLog(UUID id) {
        return pumpRepository.statusLog(id).stream().map(l -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("fromStatus", l.getFromStatus());
            m.put("toStatus", l.getToStatus());
            m.put("eventType", l.getEventType());
            m.put("reason", l.getReason());
            m.put("changedAt", l.getChangedAt());
            return m;
        }).collect(Collectors.toList());
    }

    /** 泵車日历：默认今起 7 天。 */
    public List<Map<String, Object>> calendar(UUID pumpId, LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now(OccupiedRange.HONG_KONG) : from;
        LocalDate end = to == null ? start.plusDays(7) : to;
        String range = "[" + LocalDateTime.of(start, java.time.LocalTime.MIN).atZone(OccupiedRange.HONG_KONG)
                + "," + LocalDateTime.of(end.plusDays(1), java.time.LocalTime.MIN)
                .atZone(OccupiedRange.HONG_KONG) + ")";
        return pumpRepository.calendar(pumpId, range);
    }

    @Transactional
    public MasterDataDtos.MaintenanceView createMaintenance(MasterDataDtos.MaintenanceCreate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        PumpRow pump = pumpRepository.get(UUID.fromString(req.getPumpId()));
        if (req.getPlannedStart() == null || req.getPlannedEnd() == null) {
            throw BizException.of(ErrorCode.BIZ_422_VALIDATION, "plannedStart", "維修工單必須填計劃起止時間");
        }
        OccupiedRange range = OccupiedRange.of(req.getPlannedStart().toInstant(), req.getPlannedEnd().toInstant());

        int seq = sequenceRepository.next("MAINTENANCE", String.valueOf(LocalDate.now().getYear()), "MO-");
        MaintenanceOrderRow row = new MaintenanceOrderRow();
        row.setMoNo(String.format("MO-%05d", seq));
        row.setPumpId(pump.getId());
        row.setType(req.getType());
        row.setFaultDesc(req.getFaultDesc());
        row.setPlannedStart(req.getPlannedStart());
        row.setPlannedEnd(req.getPlannedEnd());
        row.setVendor(req.getVendor());
        row.setCost(req.getCost());
        row.setStatus("OPEN");
        row.setDeptId(pump.getDeptId());

        // 先建单再占位：占位冲突时整个事务回滚，工单不会残留（X-08）
        MaintenanceOrderRow created = pumpRepository.createMaintenance(row, ctx.userId());
        bookingService.holdForMaintenance(pump.getId(), range, created.getId(), ctx.userId());
        // V-01：只有已到计划开工时间的维修才立即锁车；未来维修仅占 booking，不能提前把车锁死
        boolean started = !req.getPlannedStart().toInstant().isAfter(java.time.Instant.now());
        if (started && "ACTIVE".equals(pump.getAdminStatus())) {
            pumpRepository.changeAdminStatus(pump.getId(), "ACTIVE", "MAINTENANCE_LOCK",
                    "維修工單 " + created.getMoNo(), "MAINTENANCE", created.getId(), ctx.userId());
        }
        return toMaintenanceView(created);
    }

    @Transactional
    public MasterDataDtos.MaintenanceView updateMaintenance(UUID id, MasterDataDtos.MaintenanceUpdate req) {
        ScopeContext ctx = ScopeContextHolder.require();
        MaintenanceOrderRow row = pumpRepository.maintenance(id);
        row.setStatus(req.getStatus());
        row.setActualStart(req.getActualStart());
        row.setActualEnd(req.getActualEnd());
        row.setCost(req.getCost());
        if (req.getFaultDesc() != null) {
            row.setFaultDesc(req.getFaultDesc());
        }
        if (req.getVersion() != null) {
            row.setVersion(req.getVersion());
        }
        MaintenanceOrderRow updated = pumpRepository.updateMaintenance(row, ctx.userId());
        if ("DONE".equals(req.getStatus()) || "CANCELLED".equals(req.getStatus())) {
            bookingService.releaseMaintenance(id);
            PumpRow pump = pumpRepository.findRaw(row.getPumpId());
            // 同一台車可能有多張 OPEN 工單：只有全部結清才解鎖，否則維修中的車會被誤放回可派
            boolean othersOpen = pump != null && pumpRepository.countOtherOpenMaintenance(pump.getId(), id) > 0;
            if (pump != null && !othersOpen && "MAINTENANCE_LOCK".equals(pump.getAdminStatus())) {
                pumpRepository.changeAdminStatus(pump.getId(), "MAINTENANCE_LOCK", "ACTIVE",
                        "維修完成/取消 " + row.getMoNo(), "MAINTENANCE", id, ctx.userId());
            }
        }
        return toMaintenanceView(updated);
    }

    public List<MasterDataDtos.MaintenanceView> maintenanceList(UUID pumpId, String status, int page, int size) {
        return pumpRepository.maintenanceList(pumpId, status, page, size).stream()
                .map(this::toMaintenanceView).collect(Collectors.toList());
    }

    private MasterDataDtos.PumpView toView(PumpRow row) {
        MasterDataDtos.PumpView v = new MasterDataDtos.PumpView();
        v.setId(row.getId());
        v.setPumpNo(row.getPumpNo());
        v.setModelId(row.getModelId());
        v.setModelName(row.getModelName());
        v.setSizeClass(row.getSizeClass());
        v.setPlateNo(row.getPlateNo());
        v.setOwnerType(row.getOwnerType());
        v.setAdminStatus(row.getAdminStatus());
        v.setInspectionExpiry(row.getInspectionExpiry());
        v.setInsuranceExpiry(row.getInsuranceExpiry());
        v.setChassisHeight(row.getChassisHeight());
        v.setModelChassisHeight(row.getModelChassisHeight());
        v.setFootprintL(row.getModelFootprintL());
        v.setFootprintW(row.getModelFootprintW());
        v.setVersion(row.getVersion());
        return v;
    }

    private MasterDataDtos.MaintenanceView toMaintenanceView(MaintenanceOrderRow row) {
        MasterDataDtos.MaintenanceView v = new MasterDataDtos.MaintenanceView();
        v.setId(row.getId());
        v.setMoNo(row.getMoNo());
        v.setPumpId(row.getPumpId());
        v.setType(row.getType());
        v.setFaultDesc(row.getFaultDesc());
        v.setPlannedStart(row.getPlannedStart());
        v.setPlannedEnd(row.getPlannedEnd());
        v.setActualStart(row.getActualStart());
        v.setActualEnd(row.getActualEnd());
        v.setStatus(row.getStatus());
        v.setVendor(row.getVendor());
        v.setCost(row.getCost());
        return v;
    }
}
