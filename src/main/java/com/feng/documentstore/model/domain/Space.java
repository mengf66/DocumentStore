package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * @TableName space
 */
@TableName(value = "space")
@Data
public class Space {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "organization_id")
    private Long organizationId;

    @TableField(value = "type")
    private String type;

    @TableField(value = "owner_user_id")
    private Long ownerUserId;

    @TableField(value = "department_id")
    private Long departmentId;

    @TableField(value = "root_resource_id")
    private Long rootResourceId;

    @TableField(value = "status")
    private String status;

    @TableField(value = "created_at")
    private Date createdAt;

    @TableField(value = "updated_at")
    private Date updatedAt;
}
