package com.feng.documentstore.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.mapper.ResourceClosureMapper;
import com.feng.documentstore.mapper.ResourceNodeMapper;
import com.feng.documentstore.mapper.ResourceRelationMapper;
import com.feng.documentstore.mapper.SpaceMapper;
import com.feng.documentstore.model.domain.ResourceClosure;
import com.feng.documentstore.model.domain.ResourceNode;
import com.feng.documentstore.model.domain.ResourceRelation;
import com.feng.documentstore.model.domain.Space;
import com.feng.documentstore.service.SpaceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

/**
 * 空间 bootstrap：space + SPACE_ROOT + closure 自环 + 默认 resource_relation。
 * Identity: UNIQUE(organization_id, type, owner_user_id, department_id); 0 = N/A sentinel.
 */
@Service
public class SpaceServiceImpl implements SpaceService {

    /** Sentinel for owner_user_id / department_id when the field does not apply. */
    public static final long IDENTITY_NA = 0L;

    /** created_by when no acting user is available. */
    private static final long SYSTEM_BOOTSTRAP_USER_ID = 0L;

    @Autowired
    private SpaceMapper spaceMapper;

    @Autowired
    private ResourceNodeMapper resourceNodeMapper;

    @Autowired
    private ResourceClosureMapper resourceClosureMapper;

    @Autowired
    private ResourceRelationMapper resourceRelationMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void ensurePersonalSpace(Long orgId, Long userId) {
        if (orgId == null || userId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        if (findPersonalSpace(orgId, userId) != null) {
            return;
        }
        bootstrapSpace(
                orgId,
                AuthzConstants.SPACE_PERSONAL,
                userId,
                IDENTITY_NA,
                "Personal Space",
                userId,
                AuthzConstants.SUBJECT_USER,
                userId,
                AuthzConstants.REL_OWNER);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void ensureClubSpace(Long orgId) {
        ensureClubSpace(orgId, SYSTEM_BOOTSTRAP_USER_ID);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void ensureClubSpace(Long orgId, Long createdBy) {
        if (orgId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        if (findClubSpace(orgId) != null) {
            return;
        }
        bootstrapSpace(
                orgId,
                AuthzConstants.SPACE_CLUB,
                IDENTITY_NA,
                IDENTITY_NA,
                "Club Space",
                normalizeCreatedBy(createdBy),
                AuthzConstants.SUBJECT_ORGANIZATION,
                orgId,
                AuthzConstants.REL_VIEWER);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void ensureDepartmentSpace(Long orgId, Long departmentId) {
        ensureDepartmentSpace(orgId, departmentId, SYSTEM_BOOTSTRAP_USER_ID);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void ensureDepartmentSpace(Long orgId, Long departmentId, Long createdBy) {
        if (orgId == null || departmentId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        if (findDepartmentSpace(orgId, departmentId) != null) {
            return;
        }
        bootstrapSpace(
                orgId,
                AuthzConstants.SPACE_DEPARTMENT,
                IDENTITY_NA,
                departmentId,
                "Department Space",
                normalizeCreatedBy(createdBy),
                AuthzConstants.SUBJECT_DEPARTMENT,
                departmentId,
                AuthzConstants.REL_VIEWER);
    }

    private static long normalizeCreatedBy(Long createdBy) {
        if (createdBy == null || createdBy <= 0L) {
            return SYSTEM_BOOTSTRAP_USER_ID;
        }
        return createdBy;
    }

    private Space findPersonalSpace(Long orgId, Long userId) {
        return spaceMapper.selectOne(
                new LambdaQueryWrapper<Space>()
                        .eq(Space::getOrganizationId, orgId)
                        .eq(Space::getType, AuthzConstants.SPACE_PERSONAL)
                        .eq(Space::getOwnerUserId, userId)
                        .eq(Space::getDepartmentId, IDENTITY_NA));
    }

    private Space findClubSpace(Long orgId) {
        return spaceMapper.selectOne(
                new LambdaQueryWrapper<Space>()
                        .eq(Space::getOrganizationId, orgId)
                        .eq(Space::getType, AuthzConstants.SPACE_CLUB)
                        .eq(Space::getOwnerUserId, IDENTITY_NA)
                        .eq(Space::getDepartmentId, IDENTITY_NA));
    }

    private Space findDepartmentSpace(Long orgId, Long departmentId) {
        return spaceMapper.selectOne(
                new LambdaQueryWrapper<Space>()
                        .eq(Space::getOrganizationId, orgId)
                        .eq(Space::getType, AuthzConstants.SPACE_DEPARTMENT)
                        .eq(Space::getOwnerUserId, IDENTITY_NA)
                        .eq(Space::getDepartmentId, departmentId));
    }

    /**
     * Insert space, SPACE_ROOT node, self-loop closure depth 0, default relation; set root_resource_id.
     * Concurrent insert on uk_space_identity → DuplicateKeyException → no-op.
     */
    private void bootstrapSpace(
            Long orgId,
            String spaceType,
            Long ownerUserId,
            Long departmentId,
            String rootName,
            Long createdBy,
            String subjectType,
            Long subjectId,
            String relation) {
        Date now = new Date();

        Space space = new Space();
        space.setOrganizationId(orgId);
        space.setType(spaceType);
        space.setOwnerUserId(ownerUserId != null ? ownerUserId : IDENTITY_NA);
        space.setDepartmentId(departmentId != null ? departmentId : IDENTITY_NA);
        space.setRootResourceId(null);
        space.setStatus(AuthzConstants.STATUS_ACTIVE);
        space.setCreatedAt(now);
        space.setUpdatedAt(now);
        try {
            spaceMapper.insert(space);
        } catch (DuplicateKeyException ex) {
            // Another concurrent ensure won the unique identity race.
            return;
        }

        ResourceNode root = new ResourceNode();
        root.setOrganizationId(orgId);
        root.setSpaceId(space.getId());
        root.setParentId(null);
        root.setType(AuthzConstants.RESOURCE_SPACE_ROOT);
        root.setName(rootName);
        root.setCreatedBy(createdBy);
        root.setInheritanceMode(AuthzConstants.INHERIT);
        root.setStatus(AuthzConstants.STATUS_ACTIVE);
        root.setVersion(0L);
        root.setCreatedAt(now);
        root.setUpdatedAt(now);
        root.setDeletedAt(null);
        resourceNodeMapper.insert(root);

        insertSelfClosure(root.getId());

        ResourceRelation rel = new ResourceRelation();
        rel.setOrganizationId(orgId);
        rel.setResourceId(root.getId());
        rel.setSubjectType(subjectType);
        rel.setSubjectId(subjectId);
        rel.setRelation(relation);
        rel.setExpiresAt(null);
        rel.setGrantedBy(null);
        rel.setGrantSource(AuthzConstants.GRANT_SOURCE_SPACE_INITIALIZATION);
        rel.setStatus(AuthzConstants.STATUS_ACTIVE);
        rel.setCreatedAt(now);
        rel.setRevokedAt(null);
        resourceRelationMapper.insert(rel);

        space.setRootResourceId(root.getId());
        space.setUpdatedAt(now);
        spaceMapper.updateById(space);
    }

    /**
     * New node with no parent: only (self, self, 0).
     * Callers that add children later must also copy ancestors with depth+1.
     */
    private void insertSelfClosure(Long nodeId) {
        ResourceClosure self = new ResourceClosure();
        self.setAncestorId(nodeId);
        self.setDescendantId(nodeId);
        self.setDepth(0);
        resourceClosureMapper.insert(self);
    }
}
