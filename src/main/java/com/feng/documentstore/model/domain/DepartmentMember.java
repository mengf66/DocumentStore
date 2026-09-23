package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.Date;
import lombok.Data;

/**
 * @TableName department_member
 */
@TableName(value = "department_member")
@Data
public class DepartmentMember {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField(value = "department_id")
    private Long departmentId;

    @TableField(value = "user_id")
    private Long userId;

    @TableField(value = "status")
    private String status;

    @TableField(value = "joined_at")
    private Date joinedAt;

    @TableField(value = "left_at")
    private Date leftAt;
}
