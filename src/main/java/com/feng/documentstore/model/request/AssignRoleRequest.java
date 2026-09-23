package com.feng.documentstore.model.request;

import lombok.Data;

@Data
public class AssignRoleRequest {
    private Long userId;
    private String roleCode;
    private String scopeType;
    private Long scopeId;
}
