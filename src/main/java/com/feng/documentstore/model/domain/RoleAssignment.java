package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * @TableName role_assignment
 */
@TableName(value = "role_assignment")
@Data
public class RoleAssignment {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "user_id")
    private Long userId;

    @TableField(value = "role_code")
    private String roleCode;

    @TableField(value = "scope_type")
    private String scopeType;

    @TableField(value = "scope_id")
    private Long scopeId;

    @TableField(value = "granted_by")
    private Long grantedBy;

    @TableField(value = "created_at")
    private Date createdAt;
}
