package com.feng.documentstore.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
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
import com.feng.documentstore.model.response.AuthorizationDecision;
import com.feng.documentstore.service.AuditService;
import com.feng.documentstore.service.AuthorizationService;
import com.feng.documentstore.service.ResourceService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 资源树 CRUD、closure 维护、回收站级联。
 * ResourceClosure 无 @TableId，闭包查询用列名。update-strategy=not_null，清空 deleted_at / trash_cohort 走 UpdateWrapper.set。
 * 回收站批次用 trash_cohort（UUID），不用 deleted_at：DATETIME 只有秒精度。
 */
@Service
public class ResourceServiceImpl implements ResourceService {

    /** Closure depth of a node, including that node. Root is 0. */
    public static final int MAX_DEPTH = 32;

    /** Same N/A sentinel as space identity: 0 is not a real owner. */
    private static final long IDENTITY_NA = 0L;

    private static final int NAME_MAX = 255;

    @Autowired
    private ResourceNodeMapper resourceNodeMapper;

    @Autowired
    private ResourceClosureMapper resourceClosureMapper;

    @Autowired
    private ResourceRelationMapper resourceRelationMapper;

    @Autowired
    private SpaceMapper spaceMapper;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private AuditService auditService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(Long organizationId, Long userId, String name, String type, Long parentId, String inheritanceMode) {
        requireActor(organizationId, userId);
        if (parentId == null || StringUtils.isBlank(name) || StringUtils.isBlank(type)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        String trimmedName = name.trim();
        if (trimmedName.isEmpty() || trimmedName.length() > NAME_MAX) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        if (!AuthzConstants.RESOURCE_FOLDER.equals(type) && !AuthzConstants.RESOURCE_DOCUMENT.equals(type)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        String mode = StringUtils.isBlank(inheritanceMode) ? AuthzConstants.INHERIT : inheritanceMode.trim();
        if (!AuthzConstants.INHERIT.equals(mode) && !AuthzConstants.RESTRICTED.equals(mode)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }

        ResourceNode parent = requireNodeInOrg(organizationId, parentId);
        rejectIfPurged(parent);
        if (!AuthzConstants.STATUS_ACTIVE.equals(parent.getStatus()) || !supportsChildren(parent)) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        requireAllowed(userId, organizationId, parentId, AuthzConstants.ACTION_CREATE_CHILD);
        if (nodeDepth(parentId) + 1 > MAX_DEPTH) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        Space space = requireSpace(parent.getSpaceId(), organizationId);

        Date now = new Date();
        ResourceNode node = new ResourceNode();
        node.setOrganizationId(organizationId);
        node.setSpaceId(parent.getSpaceId());
        node.setParentId(parentId);
        node.setType(type);
        node.setName(trimmedName);
        node.setCreatedBy(userId);
        node.setInheritanceMode(mode);
        node.setStatus(AuthzConstants.STATUS_ACTIVE);
        node.setVersion(0L);
        node.setCreatedAt(now);
        node.setUpdatedAt(now);
        node.setDeletedAt(null);
        resourceNodeMapper.insert(node);
        if (node.getId() == null) {
            throw new IllegalStateException("resource insert did not assign id");
        }
        insertClosureUnderParent(node.getId(), parentId);
        // Personal owner inherits root OWNER. Other creators get USER+EDITOR DIRECT on the new node only.
        if (!isPersonalOwner(space, userId)) {
            insertEditorRelation(organizationId, node.getId(), userId, now);
        }
        return node.getId();
    }

    @Override
    public ResourceNode get(Long organizationId, Long userId, Long resourceId) {
        requireActor(organizationId, userId);
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(userId, organizationId, resourceId, AuthzConstants.ACTION_READ);
        return node;
    }

    @Override
    public List<ResourceNode> listChildren(Long organizationId, Long userId, Long parentId) {
        requireActor(organizationId, userId);
        ResourceNode parent = requireNodeInOrg(organizationId, parentId);
        rejectIfPurged(parent);
        requireAllowed(userId, organizationId, parentId, AuthzConstants.ACTION_READ);
        // Column names: unit tests have no MyBatis lambda cache, and underscore mapping is off.
        List<ResourceNode> children = resourceNodeMapper.selectList(
                new QueryWrapper<ResourceNode>()
                        .eq("organization_id", organizationId)
                        .eq("space_id", parent.getSpaceId())
                        .eq("parent_id", parentId)
                        .eq("status", AuthzConstants.STATUS_ACTIVE)
                        .orderByAsc("id"));
        return readableChildren(organizationId, userId, children);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void rename(Long organizationId, Long userId, Long resourceId, String name) {
        requireActor(organizationId, userId);
        if (StringUtils.isBlank(name)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        String trimmedName = name.trim();
        if (trimmedName.isEmpty() || trimmedName.length() > NAME_MAX) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(userId, organizationId, resourceId, AuthzConstants.ACTION_EDIT);
        if (!AuthzConstants.STATUS_ACTIVE.equals(node.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        UpdateWrapper<ResourceNode> uw = new UpdateWrapper<ResourceNode>();
        uw.eq("id", resourceId)
                .eq("organization_id", organizationId)
                .set("name", trimmedName)
                .set("updated_at", new Date());
        resourceNodeMapper.update(null, uw);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void move(Long organizationId, Long userId, Long resourceId, Long newParentId) {
        requireActor(organizationId, userId);
        if (resourceId == null || newParentId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        ResourceNode dest = requireNodeInOrg(organizationId, newParentId);
        rejectIfPurged(node);
        rejectIfPurged(dest);
        requireAllowed(userId, organizationId, resourceId, AuthzConstants.ACTION_EDIT);
        requireAllowed(userId, organizationId, newParentId, AuthzConstants.ACTION_CREATE_CHILD);
        if (AuthzConstants.RESOURCE_SPACE_ROOT.equals(node.getType())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (!AuthzConstants.STATUS_ACTIVE.equals(node.getStatus()) || !AuthzConstants.STATUS_ACTIVE.equals(dest.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (!supportsChildren(dest)) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (node.getSpaceId() == null || !node.getSpaceId().equals(dest.getSpaceId())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (resourceId.equals(newParentId) || isInSubtree(resourceId, newParentId)) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (nodeDepth(newParentId) + 1 + subtreeHeight(resourceId) > MAX_DEPTH) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (newParentId.equals(node.getParentId())) {
            return;
        }
        Date now = new Date();
        UpdateWrapper<ResourceNode> uw = new UpdateWrapper<ResourceNode>();
        uw.eq("id", resourceId)
                .eq("organization_id", organizationId)
                .set("parent_id", newParentId)
                .set("updated_at", now);
        resourceNodeMapper.update(null, uw);
        rebuildClosure(resourceId, newParentId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void trash(Long organizationId, Long userId, Long resourceId) {
        requireActor(organizationId, userId);
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(userId, organizationId, resourceId, AuthzConstants.ACTION_DELETE);
        if (AuthzConstants.RESOURCE_SPACE_ROOT.equals(node.getType())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (!AuthzConstants.STATUS_ACTIVE.equals(node.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        Date now = new Date();
        trashActiveSubtree(organizationId, resourceId, now);
        auditService.record(organizationId, userId, AuthzConstants.AUDIT_TRASH, resourceId,
                AuthzConstants.RESULT_SUCCESS, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void restore(Long organizationId, Long userId, Long resourceId) {
        requireActor(organizationId, userId);
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(userId, organizationId, resourceId, AuthzConstants.ACTION_RESTORE);
        if (!AuthzConstants.STATUS_TRASHED.equals(node.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        Date now = new Date();
        activateTrashCohort(organizationId, node, now);
        Space space = requireSpace(node.getSpaceId(), organizationId);
        if (node.getId() != null && node.getId().equals(space.getRootResourceId())) {
            return;
        }
        if (needsReparent(node, organizationId)) {
            Long rootId = space.getRootResourceId();
            if (rootId == null || rootId.equals(node.getId())) {
                throw new BusinessException(ErrorCode.CONFLICT);
            }
            ResourceNode root = requireNodeInOrg(organizationId, rootId);
            if (!AuthzConstants.STATUS_ACTIVE.equals(root.getStatus()) || !node.getSpaceId().equals(root.getSpaceId())) {
                throw new BusinessException(ErrorCode.CONFLICT);
            }
            // Team roots are shared VIEWER. Reparenting an INHERIT node there would
            // expose a formerly private subtree. Personal roots are the owner's grant;
            // forcing RESTRICTED would hide the doc from the owner after they leave.
            UpdateWrapper<ResourceNode> uw = new UpdateWrapper<ResourceNode>();
            uw.eq("id", resourceId)
                    .eq("organization_id", organizationId)
                    .set("parent_id", rootId)
                    .set("updated_at", now);
            if (isTeamSpace(space)) {
                uw.set("inheritance_mode", AuthzConstants.RESTRICTED);
            }
            resourceNodeMapper.update(null, uw);
            rebuildClosure(resourceId, rootId);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void purge(Long organizationId, Long userId, Long resourceId) {
        requireActor(organizationId, userId);
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(userId, organizationId, resourceId, AuthzConstants.ACTION_PURGE);
        if (!AuthzConstants.STATUS_TRASHED.equals(node.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        if (AuthzConstants.RESOURCE_SPACE_ROOT.equals(node.getType())) {
            throw new BusinessException(ErrorCode.CONFLICT);
        }
        Date now = new Date();
        purgeTrashCohort(organizationId, node, now);
        auditService.record(organizationId, userId, AuthzConstants.ACTION_PURGE, resourceId,
                AuthzConstants.RESULT_SUCCESS, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void share(Long organizationId, Long actorUserId, Long resourceId, Long targetUserId, String relation) {
        requireActor(organizationId, actorUserId);
        if (targetUserId == null || targetUserId.longValue() <= 0L || StringUtils.isBlank(relation)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        String rel = relation.trim();
        if (!isShareRelation(rel)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(actorUserId, organizationId, resourceId, AuthzConstants.ACTION_SHARE);
        Date now = new Date();
        ResourceRelation existing = findUserRelation(resourceId, targetUserId);
        if (existing == null) {
            ResourceRelation row = new ResourceRelation();
            row.setOrganizationId(organizationId);
            row.setResourceId(resourceId);
            row.setSubjectType(AuthzConstants.SUBJECT_USER);
            row.setSubjectId(targetUserId);
            row.setRelation(rel);
            row.setExpiresAt(null);
            row.setGrantedBy(actorUserId);
            row.setGrantSource(AuthzConstants.GRANT_SOURCE_DIRECT);
            row.setStatus(AuthzConstants.STATUS_ACTIVE);
            row.setCreatedAt(now);
            row.setRevokedAt(null);
            resourceRelationMapper.insert(row);
            return;
        }
        // uk_rel is (resource_id, subject_type, subject_id): update in place, including REVOKED → ACTIVE.
        // Clear expires_at so a prior expiry cannot linger after a fresh share.
        UpdateWrapper<ResourceRelation> uw = new UpdateWrapper<ResourceRelation>();
        uw.eq("id", existing.getId())
                .set("relation", rel)
                .set("status", AuthzConstants.STATUS_ACTIVE)
                .set("granted_by", actorUserId)
                .set("grant_source", AuthzConstants.GRANT_SOURCE_DIRECT)
                .set("expires_at", null)
                .set("revoked_at", null);
        resourceRelationMapper.update(null, uw);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revokeShare(Long organizationId, Long actorUserId, Long resourceId, Long targetUserId) {
        requireActor(organizationId, actorUserId);
        if (targetUserId == null || targetUserId.longValue() <= 0L) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(actorUserId, organizationId, resourceId, AuthzConstants.ACTION_SHARE);
        ResourceRelation existing = findUserRelation(resourceId, targetUserId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        if (AuthzConstants.STATUS_REVOKED.equals(existing.getStatus())) {
            return;
        }
        Date now = new Date();
        UpdateWrapper<ResourceRelation> uw = new UpdateWrapper<ResourceRelation>();
        uw.eq("id", existing.getId())
                .set("status", AuthzConstants.STATUS_REVOKED)
                .set("revoked_at", now);
        resourceRelationMapper.update(null, uw);
    }

    @Override
    public List<ResourceRelation> listAcl(Long organizationId, Long actorUserId, Long resourceId) {
        requireActor(organizationId, actorUserId);
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireAllowed(actorUserId, organizationId, resourceId, AuthzConstants.ACTION_SHARE);
        List<ResourceRelation> rows = resourceRelationMapper.selectList(
                new QueryWrapper<ResourceRelation>()
                        .eq("resource_id", resourceId)
                        .eq("subject_type", AuthzConstants.SUBJECT_USER)
                        .eq("status", AuthzConstants.STATUS_ACTIVE)
                        .orderByAsc("id"));
        return rows == null ? Collections.<ResourceRelation>emptyList() : rows;
    }

    /**
     * One UUID for this trash. Only ACTIVE descendants are updated, so an already TRASHED child keeps its cohort.
     */
    private void trashActiveSubtree(Long organizationId, Long resourceId, Date now) {
        String cohort = UUID.randomUUID().toString();
        List<Long> ids = descendantIds(resourceId);
        UpdateWrapper<ResourceNode> uw = new UpdateWrapper<ResourceNode>();
        uw.in("id", ids)
                .eq("organization_id", organizationId)
                .eq("status", AuthzConstants.STATUS_ACTIVE)
                .set("status", AuthzConstants.STATUS_TRASHED)
                .set("deleted_at", now)
                .set("trash_cohort", cohort)
                .set("updated_at", now);
        resourceNodeMapper.update(null, uw);
    }

    /**
     * Same trash_cohort as this node. Independently trashed descendants stay TRASHED.
     */
    private void activateTrashCohort(Long organizationId, ResourceNode node, Date now) {
        List<Long> restoreIds = cohortIds(organizationId, node, AuthzConstants.STATUS_TRASHED);
        UpdateWrapper<ResourceNode> uw = new UpdateWrapper<ResourceNode>();
        uw.in("id", restoreIds)
                .eq("organization_id", organizationId)
                .eq("status", AuthzConstants.STATUS_TRASHED)
                .set("status", AuthzConstants.STATUS_ACTIVE)
                .set("deleted_at", null)
                .set("trash_cohort", null)
                .set("updated_at", now);
        resourceNodeMapper.update(null, uw);
    }

    /**
     * PURGE is recycle-bin only. ACTIVE descendants and other trash cohorts are left alone.
     */
    private void purgeTrashCohort(Long organizationId, ResourceNode node, Date now) {
        List<Long> purgeIds = cohortIds(organizationId, node, AuthzConstants.STATUS_TRASHED);
        UpdateWrapper<ResourceNode> uw = new UpdateWrapper<ResourceNode>();
        uw.in("id", purgeIds)
                .eq("organization_id", organizationId)
                .eq("status", AuthzConstants.STATUS_TRASHED)
                .set("status", AuthzConstants.STATUS_PURGED)
                .set("updated_at", now);
        resourceNodeMapper.update(null, uw);
    }

    /**
     * Node itself, plus descendants in the same status with the same trash_cohort.
     * Blank cohort matches only the node so a legacy row cannot sweep other rows.
     */
    private List<Long> cohortIds(Long organizationId, ResourceNode node, String status) {
        List<Long> ids = new ArrayList<Long>();
        ids.add(node.getId());
        if (StringUtils.isBlank(node.getTrashCohort())) {
            return ids;
        }
        List<ResourceNode> loaded = resourceNodeMapper.selectBatchIds(descendantIds(node.getId()));
        if (loaded == null) {
            return ids;
        }
        for (ResourceNode candidate : loaded) {
            if (candidate == null || candidate.getId() == null || candidate.getId().equals(node.getId())) {
                continue;
            }
            if (!organizationId.equals(candidate.getOrganizationId())) {
                continue;
            }
            if (!status.equals(candidate.getStatus())) {
                continue;
            }
            if (!node.getTrashCohort().equals(candidate.getTrashCohort())) {
                continue;
            }
            ids.add(candidate.getId());
        }
        return ids;
    }

    private static boolean isTeamSpace(Space space) {
        return AuthzConstants.SPACE_DEPARTMENT.equals(space.getType())
                || AuthzConstants.SPACE_CLUB.equals(space.getType());
    }

    private boolean needsReparent(ResourceNode node, Long organizationId) {
        if (node.getId() != null && AuthzConstants.RESOURCE_SPACE_ROOT.equals(node.getType())) {
            return false;
        }
        if (node.getParentId() == null || node.getParentId().equals(node.getId())) {
            return true;
        }
        ResourceNode parent = resourceNodeMapper.selectById(node.getParentId());
        if (parent == null || !organizationId.equals(parent.getOrganizationId())) {
            return true;
        }
        if (node.getSpaceId() == null || !node.getSpaceId().equals(parent.getSpaceId())) {
            return true;
        }
        return !AuthzConstants.STATUS_ACTIVE.equals(parent.getStatus());
    }

    private void rebuildClosure(Long subtreeRootId, Long subtreeRootParentId) {
        List<ResourceClosure> oldRows = new ArrayList<ResourceClosure>(closuresBy("ancestor_id", subtreeRootId));
        Collections.sort(oldRows, new Comparator<ResourceClosure>() {
            @Override
            public int compare(ResourceClosure left, ResourceClosure right) {
                return Integer.compare(closureDepth(left), closureDepth(right));
            }
        });
        List<Long> orderedIds = new ArrayList<Long>();
        for (ResourceClosure row : oldRows) {
            if (row.getDescendantId() != null && !orderedIds.contains(row.getDescendantId())) {
                orderedIds.add(row.getDescendantId());
            }
        }
        if (!orderedIds.contains(subtreeRootId)) {
            orderedIds.add(0, subtreeRootId);
        }
        List<ResourceNode> nodes = resourceNodeMapper.selectBatchIds(orderedIds);
        Map<Long, Long> parentById = new HashMap<Long, Long>();
        if (nodes != null) {
            for (ResourceNode loaded : nodes) {
                if (loaded != null && loaded.getId() != null) {
                    parentById.put(loaded.getId(), loaded.getParentId());
                }
            }
        }
        parentById.put(subtreeRootId, subtreeRootParentId);
        resourceClosureMapper.delete(new QueryWrapper<ResourceClosure>().in("descendant_id", orderedIds));
        for (Long id : orderedIds) {
            if (!parentById.containsKey(id)) {
                throw new BusinessException(ErrorCode.CONFLICT);
            }
            insertClosureUnderParent(id, parentById.get(id));
        }
    }

    /**
     * Self depth 0, plus every ancestor of parent at depth+1. Direct parent link is written even if parent closure is missing.
     */
    private void insertClosureUnderParent(Long nodeId, Long parentId) {
        insertLink(nodeId, nodeId, 0);
        if (parentId == null) {
            return;
        }
        boolean linkedParent = false;
        Set<Long> seen = new HashSet<Long>();
        for (ResourceClosure ancestor : closuresBy("descendant_id", parentId)) {
            if (ancestor.getAncestorId() == null || !seen.add(ancestor.getAncestorId())) {
                continue;
            }
            int depth = ancestor.getDepth() == null ? 1 : ancestor.getDepth() + 1;
            insertLink(ancestor.getAncestorId(), nodeId, depth);
            if (parentId.equals(ancestor.getAncestorId())) {
                linkedParent = true;
            }
        }
        if (!linkedParent) {
            insertLink(parentId, nodeId, 1);
        }
    }

    private void insertLink(Long ancestorId, Long descendantId, int depth) {
        ResourceClosure link = new ResourceClosure();
        link.setAncestorId(ancestorId);
        link.setDescendantId(descendantId);
        link.setDepth(depth);
        resourceClosureMapper.insert(link);
    }

    private void insertEditorRelation(Long organizationId, Long resourceId, Long userId, Date now) {
        ResourceRelation rel = new ResourceRelation();
        rel.setOrganizationId(organizationId);
        rel.setResourceId(resourceId);
        rel.setSubjectType(AuthzConstants.SUBJECT_USER);
        rel.setSubjectId(userId);
        rel.setRelation(AuthzConstants.REL_EDITOR);
        rel.setExpiresAt(null);
        rel.setGrantedBy(userId);
        rel.setGrantSource(AuthzConstants.GRANT_SOURCE_DIRECT);
        rel.setStatus(AuthzConstants.STATUS_ACTIVE);
        rel.setCreatedAt(now);
        rel.setRevokedAt(null);
        resourceRelationMapper.insert(rel);
    }

    private ResourceRelation findUserRelation(Long resourceId, Long targetUserId) {
        List<ResourceRelation> rows = resourceRelationMapper.selectList(
                new QueryWrapper<ResourceRelation>()
                        .eq("resource_id", resourceId)
                        .eq("subject_type", AuthzConstants.SUBJECT_USER)
                        .eq("subject_id", targetUserId)
                        .last("LIMIT 1"));
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        return rows.get(0);
    }

    private static boolean isShareRelation(String relation) {
        return AuthzConstants.REL_VIEWER.equals(relation)
                || AuthzConstants.REL_EDITOR.equals(relation)
                || AuthzConstants.REL_OWNER.equals(relation);
    }

    private List<Long> descendantIds(Long ancestorId) {
        LinkedHashSet<Long> ids = new LinkedHashSet<Long>();
        for (ResourceClosure row : closuresBy("ancestor_id", ancestorId)) {
            if (row.getDescendantId() != null) {
                ids.add(row.getDescendantId());
            }
        }
        ids.add(ancestorId);
        return new ArrayList<Long>(ids);
    }

    private int nodeDepth(Long nodeId) {
        int max = 0;
        for (ResourceClosure row : closuresBy("descendant_id", nodeId)) {
            if (row.getDepth() != null && row.getDepth() > max) {
                max = row.getDepth();
            }
        }
        return max;
    }

    private int subtreeHeight(Long ancestorId) {
        int max = 0;
        for (ResourceClosure row : closuresBy("ancestor_id", ancestorId)) {
            if (row.getDepth() != null && row.getDepth() > max) {
                max = row.getDepth();
            }
        }
        return max;
    }

    private boolean isInSubtree(Long ancestorId, Long candidateId) {
        if (ancestorId == null || candidateId == null || ancestorId.equals(candidateId)) {
            return ancestorId != null && ancestorId.equals(candidateId);
        }
        Integer count = resourceClosureMapper.selectCount(
                new QueryWrapper<ResourceClosure>()
                        .eq("ancestor_id", ancestorId)
                        .eq("descendant_id", candidateId)
                        .gt("depth", 0));
        return count != null && count.intValue() > 0;
    }

    private List<ResourceClosure> closuresBy(String column, Long id) {
        List<ResourceClosure> rows = resourceClosureMapper.selectList(
                new QueryWrapper<ResourceClosure>().eq(column, id));
        return rows == null ? Collections.<ResourceClosure>emptyList() : rows;
    }

    private ResourceNode requireNodeInOrg(Long organizationId, Long resourceId) {
        if (resourceId == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ResourceNode node = resourceNodeMapper.selectById(resourceId);
        if (node == null || node.getOrganizationId() == null || !organizationId.equals(node.getOrganizationId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return node;
    }

    private Space requireSpace(Long spaceId, Long organizationId) {
        if (spaceId == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        Space space = spaceMapper.selectById(spaceId);
        if (space == null || space.getOrganizationId() == null || !organizationId.equals(space.getOrganizationId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return space;
    }

    private void requireAllowed(Long userId, Long organizationId, Long resourceId, String action) {
        AuthorizationDecision decision = authorizationService.check(userId, organizationId, resourceId, action);
        if (decision != null && decision.isAllowed()) {
            return;
        }
        String reason = decision == null ? null : decision.getReasonCode();
        if (AuthorizationDecision.REASON_RESOURCE_NOT_FOUND.equals(reason)
                || AuthorizationDecision.REASON_CROSS_ORGANIZATION.equals(reason)
                || AuthorizationDecision.REASON_RESOURCE_PURGED.equals(reason)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        if (AuthorizationDecision.REASON_USER_NOT_FOUND.equals(reason)
                || AuthorizationDecision.REASON_ACCOUNT_DISABLED.equals(reason)
                || AuthorizationDecision.REASON_INVALID_REQUEST.equals(reason)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private static void requireActor(Long organizationId, Long userId) {
        if (organizationId == null || organizationId.longValue() <= 0L || userId == null || userId.longValue() <= 0L) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
    }

    private static void rejectIfPurged(ResourceNode node) {
        if (node != null && AuthzConstants.STATUS_PURGED.equals(node.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }

    private List<ResourceNode> readableChildren(Long organizationId, Long userId, List<ResourceNode> children) {
        if (children == null || children.isEmpty()) {
            return Collections.emptyList();
        }
        List<ResourceNode> visible = new ArrayList<ResourceNode>();
        for (ResourceNode child : children) {
            if (child == null || child.getId() == null) {
                continue;
            }
            if (authorizationService.can(userId, organizationId, child.getId(), AuthzConstants.ACTION_READ)) {
                visible.add(child);
            }
        }
        return visible;
    }

    private static boolean supportsChildren(ResourceNode node) {
        return AuthzConstants.RESOURCE_SPACE_ROOT.equals(node.getType())
                || AuthzConstants.RESOURCE_FOLDER.equals(node.getType());
    }

    private static boolean isPersonalOwner(Space space, Long userId) {
        if (space == null || !AuthzConstants.SPACE_PERSONAL.equals(space.getType()) || !isRealId(userId)) {
            return false;
        }
        return isRealId(space.getOwnerUserId()) && space.getOwnerUserId().equals(userId);
    }

    private static boolean isRealId(Long id) {
        return id != null && id.longValue() != IDENTITY_NA;
    }

    private static int closureDepth(ResourceClosure closure) {
        if (closure == null || closure.getDepth() == null) {
            return Integer.MAX_VALUE;
        }
        return closure.getDepth();
    }
}
