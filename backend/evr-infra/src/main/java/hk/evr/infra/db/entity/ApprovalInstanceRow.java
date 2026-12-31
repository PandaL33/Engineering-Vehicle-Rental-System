package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 审批实例（§3.8 / §6.2）。
 *
 * <p>唯一维度是「审批对象 + 流程 + 节点」（NB-05）；{@code order_id} 仅为查询冗余列，
 * 不参与唯一性（1 订单 N 派工 N 施工單，每张施工單都要独立走 AP-7）。
 */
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

    private String flowCode;
    private Integer flowVersion;
    private String objectType;
    private UUID objectId;
    private String nodeCode;
    private String mode;
    private String quorum;
    /** B-05：建实例时固化的应有审批数，会签判定只比这个数。 */
    private Integer expectedTaskCount;
    private Integer repairCount;
    private OffsetDateTime escalatedAt;
}
