package com.feng.documentstore.model.response;

import lombok.Data;

/**
 * 单资源动作判定结果。
 */
@Data
public class AuthorizationDecision {

    public static final String REASON_ALLOWED_BY_GOVERNANCE = "ALLOWED_BY_GOVERNANCE";
    public static final String REASON_ALLOWED_BY_SPACE_OWNER = "ALLOWED_BY_SPACE_OWNER";
    public static final String REASON_ALLOWED_BY_DIRECT_RELATION = "ALLOWED_BY_DIRECT_RELATION";
    public static final String REASON_ALLOWED_BY_INHERITED_RELATION = "ALLOWED_BY_INHERITED_RELATION";

    public static final String REASON_INVALID_REQUEST = "INVALID_REQUEST";
    public static final String REASON_USER_NOT_FOUND = "USER_NOT_FOUND";
    public static final String REASON_ACCOUNT_DISABLED = "ACCOUNT_DISABLED";
    public static final String REASON_RESOURCE_NOT_FOUND = "RESOURCE_NOT_FOUND";
    public static final String REASON_CROSS_ORGANIZATION = "CROSS_ORGANIZATION_OPERATION";
    public static final String REASON_RESOURCE_PURGED = "RESOURCE_PURGED";
    public static final String REASON_RESOURCE_TRASHED = "RESOURCE_TRASHED";
    public static final String REASON_ACTION_NOT_APPLICABLE = "ACTION_NOT_APPLICABLE";
    public static final String REASON_MEMBERSHIP_INACTIVE = "MEMBERSHIP_INACTIVE";
    public static final String REASON_INSUFFICIENT_PERMISSION = "INSUFFICIENT_PERMISSION";

    private boolean allowed;

    private String reasonCode;

    private String matchedSource;

    private String matchedRelation;
}
