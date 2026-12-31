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

    public List<ShortageAlertRow> pending(LocalDate from) {
        return mapper.pendingAlerts(from);
    }

    public UUID newId() {
        return UuidV7.generate();
    }
}
