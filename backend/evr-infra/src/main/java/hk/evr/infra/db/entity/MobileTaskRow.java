package hk.evr.infra.db.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/** 移动端「我的任务」投影：派工 + 订单 + 施工單状态，一次查询返回。 */
@Getter
@Setter
public class MobileTaskRow {

    private UUID assignmentId;
    private UUID orderId;
    private String orderNo;
    private String customerName;
    private String siteName;
    private LocalDate workDate;
    private LocalTime timeFrom;
    private LocalTime timeTo;
    private String pumpNo;
    private String assignmentStatus;
    private UUID worksheetId;
    private String worksheetNo;
    private String reviewStatus;
}
