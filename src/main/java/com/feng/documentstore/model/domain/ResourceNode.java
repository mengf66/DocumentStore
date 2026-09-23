package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * @TableName resource_node
 */
@TableName(value = "resource_node")
@Data
public class ResourceNode {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "organization_id")
    private Long organizationId;

    @TableField(value = "space_id")
    private Long spaceId;

    @TableField(value = "parent_id")
    private Long parentId;

    @TableField(value = "type")
    private String type;

    @TableField(value = "name")
    private String name;

    @TableField(value = "created_by")
    private Long createdBy;

    @TableField(value = "inheritance_mode")
    private String inheritanceMode;

    @TableField(value = "status")
    private String status;

    @TableField(value = "version")
    private Long version;

    @TableField(value = "created_at")
    private Date createdAt;

    @TableField(value = "updated_at")
    private Date updatedAt;

    @TableField(value = "deleted_at")
    private Date deletedAt;

    @TableField(value = "trash_cohort")
    private String trashCohort;
}
