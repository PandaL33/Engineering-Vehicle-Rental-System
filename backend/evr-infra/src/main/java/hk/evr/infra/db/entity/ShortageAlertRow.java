package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 泵車短缺告警（F-1701；幂等键 work_date + pump_model_id）。 */
@Getter
@Setter
@TableName("shortage_alert")
public class ShortageAlertRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private LocalDate workDate;
    private UUID pumpModelId;
    private Integer demandQty;
    private Integer availQty;
    private Integer gap;
    private String orderNos;
    private String level;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    // 联表只读字段
    private transient String pumpModelName;
}
