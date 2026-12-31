package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 审批任务（§3.8 / F-1505）：一会签节点每部门一条；department_task 仅作执行记录。 */
@Getter
@Setter
@TableName("approval_task")
public class ApprovalTaskRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID instanceId;
    private String nodeCode;
    private String deptCode;
    private UUID assigneeId;
    private UUID originalAssigneeId;
    private String status;
    private String decisionNote;
    private OffsetDateTime decidedAt;
    private String decidedIp;
    private String decidedDevice;
    private Boolean isProxy;
    private String proxyReason;
    private OffsetDateTime slaDueAt;
    private OffsetDateTime notifiedAt;
    private OffsetDateTime escalatedAt;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
