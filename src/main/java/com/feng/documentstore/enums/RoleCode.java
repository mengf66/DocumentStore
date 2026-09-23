package com.feng.documentstore.enums;

/**
 * 组织角色编码（与 AuthzConstants / role_assignment.role_code 一致）。
 */
public enum RoleCode {
    CLUB_ADMIN,
    DEPARTMENT_LEADER;

    public String code() {
        return name();
    }
}
