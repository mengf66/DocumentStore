package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * @TableName share_link
 */
@TableName(value = "share_link")
@Data
public class ShareLink {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "organization_id")
    private Long organizationId;

    @TableField(value = "resource_id")
    private Long resourceId;

    @TableField(value = "link_type")
    private String linkType;

    /** SHA-256 hex of the raw token. The raw token is never stored. */
    @TableField(value = "token_hash")
    private String tokenHash;

    @TableField(value = "relation")
    private String relation;

    @TableField(value = "expires_at")
    private Date expiresAt;

    @TableField(value = "max_claims")
    private Integer maxClaims;

    /** L2 claim count. For PUBLIC_VIEW with max_claims set, this is the successful read count. */
    @TableField(value = "claimed_count")
    private Integer claimedCount;

    @TableField(value = "status")
    private String status;

    @TableField(value = "created_by")
    private Long createdBy;

    @TableField(value = "created_at")
    private Date createdAt;
}
