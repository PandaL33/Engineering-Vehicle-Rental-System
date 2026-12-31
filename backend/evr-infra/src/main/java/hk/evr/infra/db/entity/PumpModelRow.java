package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** 泵車型号（H-01 唯一判据 size_class）。 */
@Getter
@Setter
@TableName("pump_model")
public class PumpModelRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String code;
    private String name;
    private String sizeClass;
    private BigDecimal boomLength;
    private BigDecimal footprintL;
    private BigDecimal footprintW;
    private BigDecimal footprintH;
    private BigDecimal chassisHeight;
    private BigDecimal tareWeight;
    private Boolean isActive;
}
