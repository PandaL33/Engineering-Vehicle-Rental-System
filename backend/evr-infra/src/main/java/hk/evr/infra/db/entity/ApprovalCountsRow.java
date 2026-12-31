package hk.evr.infra.db.entity;

import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 审批任务计数（§3.8 唯一口径：EXPIRED 既不算通过也不算存活）。 */
@Getter
@Setter
public class ApprovalCountsRow {

    private int approved;
    private int alive;
    private int expired;
    private int total;
}
