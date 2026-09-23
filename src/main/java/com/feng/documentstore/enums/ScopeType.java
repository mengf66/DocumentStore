package com.feng.documentstore.enums;

/**
 * 角色作用域类型（与 AuthzConstants / role_assignment.scope_type 一致）。
 */
public enum ScopeType {
    ORGANIZATION,
    DEPARTMENT;

    public String code() {
        return name();
    }
}
