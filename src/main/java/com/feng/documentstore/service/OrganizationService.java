package com.feng.documentstore.service;

import com.feng.documentstore.model.domain.Organization;

import java.util.List;

/**
 * 组织/部门/成员/角色领域服务。
 */
public interface OrganizationService {

    Long createOrganization(String name, Long creatorUserId);

    void addMember(Long orgId, Long userId, Long operatorId);

    void removeMember(Long orgId, Long userId, Long operatorId);

    Long createDepartment(Long orgId, String name, Long parentId, Long operatorId);

    void addDepartmentMember(Long orgId, Long deptId, Long userId, Long operatorId);

    void assignRole(Long orgId, Long userId, String roleCode, String scopeType, Long scopeId, Long operatorId);

    List<Organization> listMyOrganizations(Long userId);

    boolean isActiveOrgMember(Long orgId, Long userId);

    boolean hasRole(Long userId, String roleCode, String scopeType, Long scopeId);

    List<Long> listActiveDepartmentIds(Long orgId, Long userId);
}
