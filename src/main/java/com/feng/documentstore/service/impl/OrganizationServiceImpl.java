package com.feng.documentstore.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.mapper.DepartmentMapper;
import com.feng.documentstore.mapper.DepartmentMemberMapper;
import com.feng.documentstore.mapper.OrganizationMapper;
import com.feng.documentstore.mapper.OrganizationMemberMapper;
import com.feng.documentstore.mapper.RoleAssignmentMapper;
import com.feng.documentstore.model.domain.Department;
import com.feng.documentstore.model.domain.DepartmentMember;
import com.feng.documentstore.model.domain.Organization;
import com.feng.documentstore.model.domain.OrganizationMember;
import com.feng.documentstore.model.domain.RoleAssignment;
import com.feng.documentstore.service.OrganizationService;
import com.feng.documentstore.service.SpaceService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 组织/部门/成员/角色服务实现。
 */
@Service
public class OrganizationServiceImpl implements OrganizationService {

    @Autowired
    private OrganizationMapper organizationMapper;

    @Autowired
    private OrganizationMemberMapper organizationMemberMapper;

    @Autowired
    private DepartmentMapper departmentMapper;

    @Autowired
    private DepartmentMemberMapper departmentMemberMapper;

    @Autowired
    private RoleAssignmentMapper roleAssignmentMapper;

    @Lazy
    @Autowired
    private SpaceService spaceService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createOrganization(String name, Long creatorUserId) {
        if (StringUtils.isBlank(name) || creatorUserId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        Date now = new Date();
        Organization org = new Organization();
        org.setName(name.trim());
        org.setStatus(AuthzConstants.STATUS_ACTIVE);
        org.setCreatedAt(now);
        org.setUpdatedAt(now);
        organizationMapper.insert(org);

        OrganizationMember member = new OrganizationMember();
        member.setOrganizationId(org.getId());
        member.setUserId(creatorUserId);
        member.setStatus(AuthzConstants.STATUS_ACTIVE);
        member.setJoinedAt(now);
        member.setLeftAt(null);
        organizationMemberMapper.insert(member);

        RoleAssignment adminRole = new RoleAssignment();
        adminRole.setUserId(creatorUserId);
        adminRole.setRoleCode(AuthzConstants.ROLE_CLUB_ADMIN);
        adminRole.setScopeType(AuthzConstants.SCOPE_ORGANIZATION);
        adminRole.setScopeId(org.getId());
        adminRole.setGrantedBy(creatorUserId);
        adminRole.setCreatedAt(now);
        roleAssignmentMapper.insert(adminRole);

        spaceService.ensureClubSpace(org.getId(), creatorUserId);
        spaceService.ensurePersonalSpace(org.getId(), creatorUserId);

        return org.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addMember(Long orgId, Long userId, Long operatorId) {
        requireOrgExists(orgId);
        requireClubAdmin(operatorId, orgId);
        if (userId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        upsertOrgMember(orgId, userId);
        spaceService.ensurePersonalSpace(orgId, userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeMember(Long orgId, Long userId, Long operatorId) {
        requireOrgExists(orgId);
        requireClubAdmin(operatorId, orgId);
        if (userId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        OrganizationMember existing = findOrgMember(orgId, userId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        // Drop org-scoped roles so hasRole cannot remain true after leave
        revokeOrgScopedRoles(userId, orgId);
        if (AuthzConstants.STATUS_LEFT.equals(existing.getStatus())) {
            return;
        }
        // update-strategy=not_null: use UpdateWrapper so left_at can be set
        UpdateWrapper<OrganizationMember> uw = new UpdateWrapper<>();
        uw.eq("id", existing.getId())
                .set("status", AuthzConstants.STATUS_LEFT)
                .set("left_at", new Date());
        organizationMemberMapper.update(null, uw);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createDepartment(Long orgId, String name, Long parentId, Long operatorId) {
        requireOrgExists(orgId);
        requireClubAdmin(operatorId, orgId);
        if (StringUtils.isBlank(name)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        if (parentId != null) {
            Department parent = requireActiveDepartment(parentId);
            if (!Objects.equals(parent.getOrganizationId(), orgId)) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "父部门不存在或不属于该组织");
            }
        }
        Date now = new Date();
        Department dept = new Department();
        dept.setOrganizationId(orgId);
        dept.setParentId(parentId);
        dept.setName(name.trim());
        dept.setStatus(AuthzConstants.STATUS_ACTIVE);
        dept.setCreatedAt(now);
        dept.setUpdatedAt(now);
        departmentMapper.insert(dept);
        spaceService.ensureDepartmentSpace(orgId, dept.getId(), operatorId);
        return dept.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addDepartmentMember(Long orgId, Long deptId, Long userId, Long operatorId) {
        if (orgId == null || deptId == null || userId == null || operatorId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        Department dept = requireActiveDepartment(deptId);
        requireDepartmentBelongsToOrg(dept, orgId);
        boolean allowed = hasRole(operatorId, AuthzConstants.ROLE_CLUB_ADMIN,
                AuthzConstants.SCOPE_ORGANIZATION, orgId)
                || hasRole(operatorId, AuthzConstants.ROLE_DEPARTMENT_LEADER,
                AuthzConstants.SCOPE_DEPARTMENT, deptId);
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        upsertDeptMember(deptId, userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void assignRole(Long orgId, Long userId, String roleCode, String scopeType, Long scopeId, Long operatorId) {
        if (orgId == null || userId == null || StringUtils.isAnyBlank(roleCode, scopeType)
                || scopeId == null || operatorId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        validateRoleScopeCombo(roleCode, scopeType);
        requireScopeBelongsToOrg(orgId, scopeType, scopeId);

        if (!hasRole(operatorId, AuthzConstants.ROLE_CLUB_ADMIN,
                AuthzConstants.SCOPE_ORGANIZATION, orgId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        if (hasRole(userId, roleCode, scopeType, scopeId)) {
            return;
        }
        RoleAssignment ra = new RoleAssignment();
        ra.setUserId(userId);
        ra.setRoleCode(roleCode);
        ra.setScopeType(scopeType);
        ra.setScopeId(scopeId);
        ra.setGrantedBy(operatorId);
        ra.setCreatedAt(new Date());
        roleAssignmentMapper.insert(ra);
    }

    @Override
    public List<Organization> listMyOrganizations(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        List<OrganizationMember> memberships = organizationMemberMapper.selectList(
                new LambdaQueryWrapper<OrganizationMember>()
                        .eq(OrganizationMember::getUserId, userId)
                        .eq(OrganizationMember::getStatus, AuthzConstants.STATUS_ACTIVE));
        if (memberships == null || memberships.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> orgIds = memberships.stream()
                .map(OrganizationMember::getOrganizationId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (orgIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Organization> orgs = organizationMapper.selectBatchIds(orgIds);
        return orgs == null ? Collections.emptyList() : orgs;
    }

    @Override
    public boolean isActiveOrgMember(Long orgId, Long userId) {
        if (orgId == null || userId == null) {
            return false;
        }
        OrganizationMember m = findOrgMember(orgId, userId);
        return m != null && AuthzConstants.STATUS_ACTIVE.equals(m.getStatus());
    }

    @Override
    public boolean hasRole(Long userId, String roleCode, String scopeType, Long scopeId) {
        if (userId == null || StringUtils.isAnyBlank(roleCode, scopeType) || scopeId == null) {
            return false;
        }
        Integer count = roleAssignmentMapper.selectCount(
                new LambdaQueryWrapper<RoleAssignment>()
                        .eq(RoleAssignment::getUserId, userId)
                        .eq(RoleAssignment::getRoleCode, roleCode)
                        .eq(RoleAssignment::getScopeType, scopeType)
                        .eq(RoleAssignment::getScopeId, scopeId));
        return count != null && count > 0;
    }

    @Override
    public List<Long> listActiveDepartmentIds(Long orgId, Long userId) {
        if (orgId == null || userId == null) {
            return Collections.emptyList();
        }
        List<Department> depts = departmentMapper.selectList(
                new LambdaQueryWrapper<Department>()
                        .eq(Department::getOrganizationId, orgId)
                        .eq(Department::getStatus, AuthzConstants.STATUS_ACTIVE));
        if (depts == null || depts.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> deptIds = depts.stream().map(Department::getId).collect(Collectors.toList());
        List<DepartmentMember> members = departmentMemberMapper.selectList(
                new LambdaQueryWrapper<DepartmentMember>()
                        .eq(DepartmentMember::getUserId, userId)
                        .eq(DepartmentMember::getStatus, AuthzConstants.STATUS_ACTIVE)
                        .in(DepartmentMember::getDepartmentId, deptIds));
        if (members == null || members.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> result = new ArrayList<>();
        for (DepartmentMember m : members) {
            if (m.getDepartmentId() != null) {
                result.add(m.getDepartmentId());
            }
        }
        return result;
    }

    private void requireOrgExists(Long orgId) {
        if (orgId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        Organization org = organizationMapper.selectById(orgId);
        if (org == null || !AuthzConstants.STATUS_ACTIVE.equals(org.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }

    private Department requireActiveDepartment(Long deptId) {
        if (deptId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        Department dept = departmentMapper.selectById(deptId);
        if (dept == null || !AuthzConstants.STATUS_ACTIVE.equals(dept.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return dept;
    }

    /**
     * Delete role_assignment rows for user within this organization:
     * CLUB_ADMIN on the org, and DEPARTMENT_LEADER on any department of the org.
     */
    private void revokeOrgScopedRoles(Long userId, Long orgId) {
        roleAssignmentMapper.delete(
                new LambdaQueryWrapper<RoleAssignment>()
                        .eq(RoleAssignment::getUserId, userId)
                        .eq(RoleAssignment::getRoleCode, AuthzConstants.ROLE_CLUB_ADMIN)
                        .eq(RoleAssignment::getScopeType, AuthzConstants.SCOPE_ORGANIZATION)
                        .eq(RoleAssignment::getScopeId, orgId));

        List<Department> depts = departmentMapper.selectList(
                new LambdaQueryWrapper<Department>()
                        .eq(Department::getOrganizationId, orgId));
        if (depts == null || depts.isEmpty()) {
            return;
        }
        List<Long> deptIds = depts.stream()
                .map(Department::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        if (deptIds.isEmpty()) {
            return;
        }
        roleAssignmentMapper.delete(
                new LambdaQueryWrapper<RoleAssignment>()
                        .eq(RoleAssignment::getUserId, userId)
                        .eq(RoleAssignment::getRoleCode, AuthzConstants.ROLE_DEPARTMENT_LEADER)
                        .eq(RoleAssignment::getScopeType, AuthzConstants.SCOPE_DEPARTMENT)
                        .in(RoleAssignment::getScopeId, deptIds));
    }

    private void requireClubAdmin(Long operatorId, Long orgId) {
        if (operatorId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        if (!hasRole(operatorId, AuthzConstants.ROLE_CLUB_ADMIN,
                AuthzConstants.SCOPE_ORGANIZATION, orgId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private OrganizationMember findOrgMember(Long orgId, Long userId) {
        return organizationMemberMapper.selectOne(
                new LambdaQueryWrapper<OrganizationMember>()
                        .eq(OrganizationMember::getOrganizationId, orgId)
                        .eq(OrganizationMember::getUserId, userId));
    }

    private void upsertOrgMember(Long orgId, Long userId) {
        OrganizationMember existing = findOrgMember(orgId, userId);
        if (existing == null) {
            OrganizationMember member = new OrganizationMember();
            member.setOrganizationId(orgId);
            member.setUserId(userId);
            member.setStatus(AuthzConstants.STATUS_ACTIVE);
            member.setJoinedAt(new Date());
            member.setLeftAt(null);
            organizationMemberMapper.insert(member);
            return;
        }
        UpdateWrapper<OrganizationMember> uw = new UpdateWrapper<>();
        uw.eq("id", existing.getId())
                .set("status", AuthzConstants.STATUS_ACTIVE)
                .set("left_at", null);
        organizationMemberMapper.update(null, uw);
    }

    private void upsertDeptMember(Long deptId, Long userId) {
        DepartmentMember existing = departmentMemberMapper.selectOne(
                new LambdaQueryWrapper<DepartmentMember>()
                        .eq(DepartmentMember::getDepartmentId, deptId)
                        .eq(DepartmentMember::getUserId, userId));
        if (existing == null) {
            DepartmentMember member = new DepartmentMember();
            member.setDepartmentId(deptId);
            member.setUserId(userId);
            member.setStatus(AuthzConstants.STATUS_ACTIVE);
            member.setJoinedAt(new Date());
            member.setLeftAt(null);
            departmentMemberMapper.insert(member);
            return;
        }
        UpdateWrapper<DepartmentMember> uw = new UpdateWrapper<>();
        uw.eq("id", existing.getId())
                .set("status", AuthzConstants.STATUS_ACTIVE)
                .set("left_at", null);
        departmentMemberMapper.update(null, uw);
    }

    private void validateRoleScopeCombo(String roleCode, String scopeType) {
        if (AuthzConstants.ROLE_CLUB_ADMIN.equals(roleCode)) {
            if (!AuthzConstants.SCOPE_ORGANIZATION.equals(scopeType)) {
                throw new BusinessException(ErrorCode.CONFLICT, "CLUB_ADMIN 只能作用于 ORGANIZATION 作用域");
            }
            return;
        }
        if (AuthzConstants.ROLE_DEPARTMENT_LEADER.equals(roleCode)) {
            if (!AuthzConstants.SCOPE_DEPARTMENT.equals(scopeType)) {
                throw new BusinessException(ErrorCode.CONFLICT, "DEPARTMENT_LEADER 只能作用于 DEPARTMENT 作用域");
            }
            return;
        }
        throw new BusinessException(ErrorCode.CONFLICT, "未知角色编码: " + roleCode);
    }

    private void requireDepartmentBelongsToOrg(Department dept, Long orgId) {
        if (!Objects.equals(dept.getOrganizationId(), orgId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "部门不存在或不属于该组织");
        }
    }

    /**
     * Path orgId must own the role scope: ORGANIZATION scopeId == orgId;
     * DEPARTMENT scopeId must be an active department of orgId.
     */
    private void requireScopeBelongsToOrg(Long orgId, String scopeType, Long scopeId) {
        if (AuthzConstants.SCOPE_ORGANIZATION.equals(scopeType)) {
            if (!Objects.equals(scopeId, orgId)) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "角色作用域组织与路径组织不一致");
            }
            requireOrgExists(orgId);
            return;
        }
        if (AuthzConstants.SCOPE_DEPARTMENT.equals(scopeType)) {
            Department dept = requireActiveDepartment(scopeId);
            requireDepartmentBelongsToOrg(dept, orgId);
            return;
        }
        throw new BusinessException(ErrorCode.CONFLICT, "未知作用域类型: " + scopeType);
    }
}
