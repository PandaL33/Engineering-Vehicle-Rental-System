package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 客户（方案 §3.3 customer）。 */
@Getter
@Setter
@TableName("customer")
public class CustomerRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private String customerNo;
    private String name;
    private String nameEn;
    private String sapCode;
    private String contactPerson;
    private String phone;
    private String billingAddress;
    private Integer paymentTermDays;
    private String currency;
    private String creditStatus;
    private String status;
    private UUID deptId;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
    private OffsetDateTime deletedAt;
}
