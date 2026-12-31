package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 機手档案（H-01/H-05）；敏感列 id_card_no_enc 不出参。 */
@Getter
@Setter
@TableName("operator")
public class OperatorRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String operatorNo;
    private String name;
    private String level;
    private String phone;
    private byte[] idCardNoEnc;
    private String homeAddress;
    private BigDecimal homeGeoLat;
    private BigDecimal homeGeoLng;
    private String employment;
    private String vendorName;
    private String status;
    private UUID deptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
