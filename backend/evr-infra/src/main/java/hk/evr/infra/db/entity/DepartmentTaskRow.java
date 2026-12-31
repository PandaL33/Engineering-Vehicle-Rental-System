package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 部门任务（四部门会签载体；dept_id/owner_dept_id 供 P-02 过滤）。 */
@Getter
@Setter
@TableName("department_task")
public class DepartmentTaskRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID orderId;
    private UUID assignmentId;
    private String deptCode;
    private String taskType;
    private String status;
    private OffsetDateTime plannedAt;
    private String payload;
    private UUID approvalTaskId;
    private UUID confirmedBy;
    private OffsetDateTime confirmedAt;
    private String rejectReason;
    private UUID deptId;
    private UUID ownerDeptId;
    /** 审批轮次（AC-25）：重提后与旧轮任务分离。 */
    private Integer roundNo;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;

    // 联表只读字段
    private transient String orderNo;
}
