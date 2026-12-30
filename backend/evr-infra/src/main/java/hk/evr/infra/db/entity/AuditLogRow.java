package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 审计日志（append-only，方案 §3.8）。应用侧只 INSERT。 */
@Getter
@Setter
@TableName("audit_log")
public class AuditLogRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private OffsetDateTime createdAt;
    private UUID actorId;
    private String actorDept;
    private String action;
    private String objectType;
    private UUID objectId;
    private String result;
    private String requestId;
    private String ip;
    private String device;
    private String ua;
    private String extra;
}
