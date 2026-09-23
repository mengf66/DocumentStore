package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * Append-only audit row. Do not store passwords, JWT, raw share tokens, or document body.
 *
 * @TableName audit_event
 */
@TableName(value = "audit_event")
@Data
public class AuditEvent {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "organization_id")
    private Long organizationId;

    /** Nullable for anonymous public read. */
    @TableField(value = "actor_user_id")
    private Long actorUserId;

    @TableField(value = "action")
    private String action;

    @TableField(value = "resource_id")
    private Long resourceId;

    @TableField(value = "target_type")
    private String targetType;

    @TableField(value = "target_id")
    private Long targetId;

    /** ALLOW / DENY / SUCCESS */
    @TableField(value = "result")
    private String result;

    @TableField(value = "reason_code")
    private String reasonCode;

    @TableField(value = "ip")
    private String ip;

    @TableField(value = "detail_json")
    private String detailJson;

    @TableField(value = "created_at")
    private Date createdAt;
}
