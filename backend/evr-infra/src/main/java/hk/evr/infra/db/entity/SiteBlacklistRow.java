package hk.evr.infra.db.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 地盤機手黑名单（H-02）。 */
@Getter
@Setter
@TableName("site_operator_blacklist")
public class SiteBlacklistRow {

    @TableId(type = IdType.INPUT)
    private UUID id;
    private UUID siteId;
    private UUID operatorId;
    private String resourceType;
    private String reason;
    private UUID addedBy;
    private OffsetDateTime addedAt;
    private OffsetDateTime releasedAt;
    private UUID releaseApprovedBy;
    private Integer version;
}
