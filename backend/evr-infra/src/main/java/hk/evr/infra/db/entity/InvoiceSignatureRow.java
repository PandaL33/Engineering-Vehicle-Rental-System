package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 发票签名（绑定单据版本；版本变化必须重新签名）。 */
@Getter
@Setter
@TableName("invoice_signature")
public class InvoiceSignatureRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID invoiceId;
    private Integer invoiceVersion;
    private UUID signerId;
    private UUID fileId;
    private String signHash;
    private OffsetDateTime signedAt;
}
