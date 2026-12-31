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

/** 泵車缺口（§3.12 / F-1701）：需求行 vs 当日可用台数，幂等落库并可直接查询。 */
@Service
public class ShortageService {

    private final ShortageRepository shortageRepository;

    public ShortageService(ShortageRepository shortageRepository) {
        this.shortageRepository = shortageRepository;
    }

    /** 重算某香港日的缺口（订单录入/改期/派工后调用，幂等）。 */
    @Transactional
    public void refresh(LocalDate workDate) {
        for (ShortageAlertRow row : shortageRepository.computeGap(workDate, dayRange(workDate))) {
            int gap = row.getDemandQty() - row.getAvailQty();
            row.setWorkDate(workDate);
            row.setGap(gap);
            row.setLevel(gap > 1 ? "HIGH" : "NORMAL");
            if (gap > 0) {
                shortageRepository.save(row);
            }
        }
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
