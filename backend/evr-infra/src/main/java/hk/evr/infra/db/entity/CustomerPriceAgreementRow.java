package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 客户协议价（命中即覆盖单价并置偏差标记）。 */
@Getter
@Setter
@TableName("customer_price_agreement")
public class CustomerPriceAgreementRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID customerId;
    private String itemType;
    private UUID pumpModelId;
    private UUID materialId;
    private BigDecimal unitPrice;
    private String currency;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private OffsetDateTime createdAt;
    private UUID createdBy;
    private OffsetDateTime updatedAt;
    private UUID updatedBy;
    private Integer version;
}
