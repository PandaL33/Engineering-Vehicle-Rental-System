package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 機手证件（H-03：按派工当日校验有效）。 */
@Getter
@Setter
@TableName("operator_license")
public class OperatorLicenseRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID operatorId;
    private String licenseType;
    private String licenseNo;
    private LocalDate validFrom;
    private LocalDate validTo;
    private UUID fileId;
    private Boolean verified;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
