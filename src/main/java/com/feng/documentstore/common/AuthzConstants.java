package com.feng.documentstore.common;

/**
 * 权限相关字符串常量（动作、关系、状态、主体、空间等）。
 */
public final class AuthzConstants {

    private AuthzConstants() {
    }

    // ---- actions ----
    public static final String ACTION_READ = "READ";
    public static final String ACTION_EDIT = "EDIT";
    public static final String ACTION_CREATE_CHILD = "CREATE_CHILD";
    public static final String ACTION_SHARE = "SHARE";
    public static final String ACTION_DELETE = "DELETE";
    public static final String ACTION_RESTORE = "RESTORE";
    public static final String ACTION_PURGE = "PURGE";

    // ---- relations ----
    public static final String REL_OWNER = "OWNER";
    public static final String REL_EDITOR = "EDITOR";
    public static final String REL_VIEWER = "VIEWER";

    // ---- resource / membership status ----
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_TRASHED = "TRASHED";
    public static final String STATUS_PURGED = "PURGED";
    public static final String STATUS_LEFT = "LEFT";
    public static final String STATUS_REVOKED = "REVOKED";
    public static final String STATUS_DISABLED = "DISABLED";

    // ---- inheritance ----
    public static final String INHERIT = "INHERIT";
    public static final String RESTRICTED = "RESTRICTED";

    // ---- share link types ----
    public static final String LINK_PUBLIC_VIEW = "PUBLIC_VIEW";
    public static final String LINK_CLAIM_VIEW = "CLAIM_VIEW";
    public static final String LINK_CLAIM_EDIT = "CLAIM_EDIT";

    // ---- subject types ----
    public static final String SUBJECT_USER = "USER";
    public static final String SUBJECT_DEPARTMENT = "DEPARTMENT";
    public static final String SUBJECT_ORGANIZATION = "ORGANIZATION";

    // ---- space types ----
    public static final String SPACE_PERSONAL = "PERSONAL";
    public static final String SPACE_DEPARTMENT = "DEPARTMENT";
    public static final String SPACE_CLUB = "CLUB";

    // ---- resource node types ----
    public static final String RESOURCE_SPACE_ROOT = "SPACE_ROOT";
    public static final String RESOURCE_FOLDER = "FOLDER";
    public static final String RESOURCE_DOCUMENT = "DOCUMENT";
    public static final String RESOURCE_FILE = "FILE";

    // ---- roles ----
    public static final String ROLE_CLUB_ADMIN = "CLUB_ADMIN";
    public static final String ROLE_DEPARTMENT_LEADER = "DEPARTMENT_LEADER";

    // ---- role scope types ----
    public static final String SCOPE_ORGANIZATION = "ORGANIZATION";
    public static final String SCOPE_DEPARTMENT = "DEPARTMENT";

    // ---- audit result ----
    public static final String RESULT_ALLOW = "ALLOW";
    public static final String RESULT_DENY = "DENY";
    public static final String RESULT_SUCCESS = "SUCCESS";

    // ---- audit action labels (business ops beyond authz action names) ----
    public static final String AUDIT_SHARE_LINK_CREATE = "SHARE_LINK_CREATE";
    public static final String AUDIT_SHARE_LINK_REVOKE = "SHARE_LINK_REVOKE";
    public static final String AUDIT_SHARE_LINK_PUBLIC_READ = "SHARE_LINK_PUBLIC_READ";
    public static final String AUDIT_SHARE_LINK_CLAIM = "SHARE_LINK_CLAIM";
    public static final String AUDIT_TRASH = "TRASH";

    // ---- grant sources ----
    public static final String GRANT_SOURCE_DIRECT = "DIRECT";
    public static final String GRANT_SOURCE_INVITATION = "INVITATION";
    public static final String GRANT_SOURCE_SPACE_INITIALIZATION = "SPACE_INITIALIZATION";
}
