package hk.evr.infra.repository;

import hk.evr.common.util.UuidV7;
import hk.evr.infra.db.entity.ShortageAlertRow;
import hk.evr.infra.mapper.ShortageMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 泵車缺口仓储（§3.12）。 */
@Repository
public class ShortageRepository {

    private final ShortageMapper mapper;

    public ShortageRepository(ShortageMapper mapper) {
        this.mapper = mapper;
    }

    public List<ShortageAlertRow> computeGap(LocalDate workDate, String dayRange) {
        return mapper.computeGap(workDate, dayRange);
    }

    public void save(ShortageAlertRow row) {
        row.setId(row.getId() == null ? UuidV7.generate() : row.getId());
        mapper.upsert(row);
    }

    public void saveAll(List<ShortageAlertRow> rows) {
        rows.forEach(this::save);
    }

    /** 缺口归零自愈：删除当日该型号告警。 */
    public void deleteByDayAndModel(LocalDate workDate, UUID pumpModelId) {
        mapper.deleteByDayAndModel(workDate, pumpModelId);
    }

    /** 当日已无需求的型号，告警一并清除。 */
    public void deleteByDayExcept(LocalDate workDate, List<UUID> keepIds) {
        mapper.deleteByDayExcept(workDate, keepIds);
    }

    /** 当日完全无缺口时清空告警。 */
    public void deleteByDay(LocalDate workDate) {
        mapper.deleteByDay(workDate);
    }

    public List<ShortageAlertRow> pending(LocalDate from) {
        return mapper.pendingAlerts(from);
    }

    public UUID newId() {
        return UuidV7.generate();
    }
}
