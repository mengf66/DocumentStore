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
     */
    void ensureClubSpace(Long orgId);

    /**
     * 确保部门有部门空间；已存在则 no-op。
     */
    void ensureDepartmentSpace(Long orgId, Long departmentId);
}
