package com.feng.documentstore.model.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * @TableName resource_closure
 */
@TableName(value = "resource_closure")
@Data
public class ResourceClosure {

    @TableField(value = "ancestor_id")
    private Long ancestorId;

    @TableField(value = "descendant_id")
    private Long descendantId;

    @TableField(value = "depth")
    private Integer depth;
}
