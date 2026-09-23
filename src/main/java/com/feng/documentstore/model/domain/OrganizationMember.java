package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * @TableName organization_member
 */
@TableName(value = "organization_member")
@Data
public class OrganizationMember {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "organization_id")
    private Long organizationId;

    @TableField(value = "user_id")
    private Long userId;

    @TableField(value = "status")
    private String status;

    @TableField(value = "joined_at")
    private Date joinedAt;

    @TableField(value = "left_at")
    private Date leftAt;
}
