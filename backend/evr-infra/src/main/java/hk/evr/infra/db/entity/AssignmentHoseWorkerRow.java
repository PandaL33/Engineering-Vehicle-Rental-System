package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 駁喉工派工（散喉部按人数确认，X-07）。 */
@Getter
@Setter
@TableName("assignment_hose_worker")
public class AssignmentHoseWorkerRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID assignmentId;
    private UUID workerOperatorId;
    private BigDecimal workHours;
    private UUID confirmedBy;
    private OffsetDateTime confirmedAt;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
