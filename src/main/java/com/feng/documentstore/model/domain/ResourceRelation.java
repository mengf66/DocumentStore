package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * @TableName resource_relation
 */
@TableName(value = "resource_relation")
@Data
public class ResourceRelation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "organization_id")
    private Long organizationId;

    @TableField(value = "resource_id")
    private Long resourceId;

    @TableField(value = "subject_type")
    private String subjectType;

    @TableField(value = "subject_id")
    private Long subjectId;

    @TableField(value = "relation")
    private String relation;

    @TableField(value = "expires_at")
    private Date expiresAt;

    @TableField(value = "granted_by")
    private Long grantedBy;

    @TableField(value = "grant_source")
    private String grantSource;

    @TableField(value = "status")
    private String status;

    @TableField(value = "created_at")
    private Date createdAt;

    @TableField(value = "revoked_at")
    private Date revokedAt;
}
