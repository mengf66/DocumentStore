package com.feng.documentstore.service;

/**
 * 空间初始化：个人 / 社团 / 部门空间及默认根关系。
 */
public interface SpaceService {

    /**
     * 确保用户在组织下有个人空间；已存在则 no-op。
     */
    void ensurePersonalSpace(Long orgId, Long userId);

    /**
     * 确保组织有社团空间；已存在则 no-op。
     * Root created_by defaults to 0 when no operator is known.
     */
    void ensureClubSpace(Long orgId);

    /**
     * Same as {@link #ensureClubSpace(Long)} with root created_by = createdBy (null/non-positive → 0).
     */
    void ensureClubSpace(Long orgId, Long createdBy);

    /**
     * 确保部门有部门空间；已存在则 no-op。
     * Root created_by defaults to 0 when no operator is known.
     */
    void ensureDepartmentSpace(Long orgId, Long departmentId);

    /**
     * Same as {@link #ensureDepartmentSpace(Long, Long)} with root created_by = createdBy (null/non-positive → 0).
     */
    void ensureDepartmentSpace(Long orgId, Long departmentId, Long createdBy);
}
