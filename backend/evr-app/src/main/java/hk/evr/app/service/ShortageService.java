package hk.evr.app.service;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.domain.dispatch.OccupiedRange;
import hk.evr.infra.db.entity.ShortageAlertRow;
import hk.evr.infra.repository.ShortageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * 泵車缺口（§3.12 / F-1701）：需求行 vs 当日可用台数，幂等落库并可直接查询。
 *
 * <p>告警必须能自愈：缺口归零（订单取消/改期/补车）后删除当日该型号的旧记录，
 * 否则运营会看到已不存在的缺口（复审重要项）。
 */
@Service
public class ShortageService {

    private final ShortageRepository shortageRepository;

    public ShortageService(ShortageRepository shortageRepository) {
        this.shortageRepository = shortageRepository;
    }

    /** 重算某香港日的缺口（订单录入/改期/派工后调用，幂等且可自愈）。 */
    @Transactional
    public void refresh(LocalDate workDate) {
        List<ShortageAlertRow> computed = shortageRepository.computeGap(workDate, dayRange(workDate));
        List<UUID> keepModelIds = new ArrayList<>();
        for (ShortageAlertRow row : computed) {
            int gap = row.getDemandQty() - row.getAvailQty();
            row.setWorkDate(workDate);
            row.setGap(gap);
            row.setLevel(levelOf(workDate, gap));
            if (gap > 0) {
                shortageRepository.save(row);
                keepModelIds.add(row.getPumpModelId());
            } else {
                shortageRepository.deleteByDayAndModel(workDate, row.getPumpModelId());
            }
        }
        if (keepModelIds.isEmpty()) {
            shortageRepository.deleteByDay(workDate);
        } else {
            shortageRepository.deleteByDayExcept(workDate, keepModelIds);
        }
    }

    /** A-05：缺口 ≥1 即告警；次日作业 → HIGH，其余 → NORMAL。 */
    private String levelOf(LocalDate workDate, int gap) {
        return gap > 0 && workDate.equals(LocalDate.now(OccupiedRange.HONG_KONG).plusDays(1)) ? "HIGH" : "NORMAL";
    }

    public List<OrderDtos.ShortageView> pending() {
        List<OrderDtos.ShortageView> list = new ArrayList<>();
        for (ShortageAlertRow row : shortageRepository.pending(LocalDate.now(OccupiedRange.HONG_KONG))) {
            OrderDtos.ShortageView v = new OrderDtos.ShortageView();
            v.setWorkDate(row.getWorkDate());
            v.setPumpModelId(row.getPumpModelId());
            v.setPumpModelName(row.getPumpModelName());
            v.setDemandQty(row.getDemandQty());
            v.setAvailQty(row.getAvailQty());
            v.setGap(row.getGap());
            v.setLevel(row.getLevel());
            v.setOrderNos(row.getOrderNos() == null || row.getOrderNos().isEmpty()
                    ? new ArrayList<>() : Arrays.asList(row.getOrderNos().split(",")));
            list.add(v);
        }
        return list;
    }

    /** 香港日的一天区间（左闭右开）。 */
    public static String dayRange(LocalDate date) {
        String from = LocalDateTime.of(date, LocalTime.MIN).atZone(OccupiedRange.HONG_KONG).toInstant().toString();
        String to = LocalDateTime.of(date.plusDays(1), LocalTime.MIN).atZone(OccupiedRange.HONG_KONG)
                .toInstant().toString();
        return "[" + from + "," + to + ")";
    }
}
