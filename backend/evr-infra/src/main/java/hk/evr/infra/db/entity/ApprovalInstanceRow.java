package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 派工审批轮次（AC-25）：T17a 重提必须递增轮次并作废旧轮。 */
@Getter
@Setter
@TableName("approval_instance")
public class ApprovalInstanceRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID orderId;
    private Integer roundNo;
    private String status;
    /** T17a 派工指紋（64 位），非累加計數。 */
    private Long revisionSum;
    private UUID submittedBy;
    private OffsetDateTime submittedAt;
    private UUID completedBy;
    private OffsetDateTime completedAt;
    private String rejectReason;
    private String changeSummary;
}
