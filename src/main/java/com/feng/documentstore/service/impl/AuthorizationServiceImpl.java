package com.feng.documentstore.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.mapper.ResourceClosureMapper;
import com.feng.documentstore.mapper.ResourceNodeMapper;
import com.feng.documentstore.mapper.ResourceRelationMapper;
import com.feng.documentstore.mapper.SpaceMapper;
import com.feng.documentstore.mapper.UserMapper;
import com.feng.documentstore.model.domain.ResourceClosure;
import com.feng.documentstore.model.domain.ResourceNode;
import com.feng.documentstore.model.domain.ResourceRelation;
import com.feng.documentstore.model.domain.Space;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.model.response.AuthorizationDecision;
import com.feng.documentstore.service.AuditService;
import com.feng.documentstore.service.AuthorizationService;
import com.feng.documentstore.service.OrganizationService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 已登录用户资源动作判定。
 * 非成员只命中 USER 关系；部门/社团主体关系与治理角色要求在籍成员。
 * INHERIT 沿 closure 由近到远；RESTRICTED 祖先及其上方关系不向下生效。
 */
@Service
public class AuthorizationServiceImpl implements AuthorizationService {

    /** Same N/A sentinel as space identity: 0 is not a real owner or department. */
    private static final long IDENTITY_NA = 0L;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private ResourceNodeMapper resourceNodeMapper;

    @Autowired
    private ResourceClosureMapper resourceClosureMapper;

    @Autowired
    private ResourceRelationMapper resourceRelationMapper;

    @Autowired
    private SpaceMapper spaceMapper;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private AuditService auditService;

    @Override
    public AuthorizationDecision check(Long userId, Long organizationId, Long resourceId, String action) {
        AuthorizationDecision decision = evaluate(userId, organizationId, resourceId, action);
        auditDecision(userId, organizationId, resourceId, action, decision);
        return decision;
    }

    private AuthorizationDecision evaluate(Long userId, Long organizationId, Long resourceId, String action) {
        if (userId == null || organizationId == null || resourceId == null || StringUtils.isBlank(action)) {
            return deny(AuthorizationDecision.REASON_INVALID_REQUEST);
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            return deny(AuthorizationDecision.REASON_USER_NOT_FOUND);
        }
        if (!AuthzConstants.STATUS_ACTIVE.equals(user.getStatus())) {
            return deny(AuthorizationDecision.REASON_ACCOUNT_DISABLED);
        }
        ResourceNode node = resourceNodeMapper.selectById(resourceId);
        if (node == null) {
            return deny(AuthorizationDecision.REASON_RESOURCE_NOT_FOUND);
        }
        if (!organizationId.equals(node.getOrganizationId())) {
            return deny(AuthorizationDecision.REASON_CROSS_ORGANIZATION);
        }
        if (AuthzConstants.STATUS_PURGED.equals(node.getStatus())) {
            return deny(AuthorizationDecision.REASON_RESOURCE_PURGED);
        }
        if (!AuthzConstants.STATUS_ACTIVE.equals(node.getStatus())
                && !AuthzConstants.STATUS_TRASHED.equals(node.getStatus())) {
            return deny(AuthorizationDecision.REASON_RESOURCE_NOT_FOUND);
        }
        if (AuthzConstants.STATUS_TRASHED.equals(node.getStatus()) && !isTrashGovernanceAction(action)) {
            return deny(AuthorizationDecision.REASON_RESOURCE_TRASHED);
        }
        if (AuthzConstants.ACTION_CREATE_CHILD.equals(action) && !supportsCreateChild(node)) {
            return deny(AuthorizationDecision.REASON_ACTION_NOT_APPLICABLE);
        }

        Space space = loadSpace(node, organizationId);
        if (space == null) {
            return deny(AuthorizationDecision.REASON_RESOURCE_NOT_FOUND);
        }

        List<ResourceNode> chain = buildChain(node);
        Map<Long, List<ResourceRelation>> relations = indexRelations(
                loadRelations(organizationId, idsOf(chain)), organizationId);
        boolean member = organizationService.isActiveOrgMember(organizationId, userId);
        if (member) {
            AuthorizationDecision governance = evaluateGovernance(userId, organizationId, action, space);
            if (governance != null) {
                return governance;
            }
        }

        // Team PURGE is CLUB_ADMIN only. OWNER/EDITOR/leader relations do not grant it.
        // Personal PURGE stays with the space owner (governance) or an OWNER relation.
        if (!isTeamSpacePurge(action, space)) {
            List<Long> deptIds = member
                    ? organizationService.listActiveDepartmentIds(organizationId, userId)
                    : Collections.<Long>emptyList();
            for (int i = 0; i < chain.size(); i++) {
                ResourceRelation hit = findGrantingRelation(
                        relations.get(chain.get(i).getId()), userId, member, deptIds, organizationId, action);
                if (hit != null) {
                    return allowRelation(i == 0, hit);
                }
            }
        }
        if (!member && !hasUserRelation(chain, relations, userId)) {
            return deny(AuthorizationDecision.REASON_MEMBERSHIP_INACTIVE);
        }
        return deny(AuthorizationDecision.REASON_INSUFFICIENT_PERMISSION);
    }

    /**
     * All denials; allows only for SHARE / DELETE / RESTORE / PURGE.
     */
    private void auditDecision(Long userId, Long organizationId, Long resourceId, String action,
                               AuthorizationDecision decision) {
        if (decision == null || auditService == null) {
            return;
        }
        if (decision.isAllowed()) {
            if (!isSensitiveAuditAction(action)) {
                return;
            }
            auditService.record(organizationId, userId, action, resourceId,
                    AuthzConstants.RESULT_ALLOW, decision.getReasonCode());
            return;
        }
        auditService.record(organizationId, userId, action, resourceId,
                AuthzConstants.RESULT_DENY, decision.getReasonCode());
    }

    private static boolean isSensitiveAuditAction(String action) {
        return AuthzConstants.ACTION_SHARE.equals(action)
                || AuthzConstants.ACTION_DELETE.equals(action)
                || AuthzConstants.ACTION_RESTORE.equals(action)
                || AuthzConstants.ACTION_PURGE.equals(action);
    }

    @Override
    public boolean can(Long userId, Long organizationId, Long resourceId, String action) {
        return check(userId, organizationId, resourceId, action).isAllowed();
    }

    /**
     * Current node, then ancestors by increasing depth. A RESTRICTED ancestor is a hard wall:
     * its relations and anything above it are not used. Current RESTRICTED nodes are not walked.
     */
    private List<ResourceNode> buildChain(ResourceNode node) {
        List<ResourceNode> chain = new ArrayList<ResourceNode>();
        chain.add(node);
        if (!AuthzConstants.INHERIT.equals(node.getInheritanceMode())) {
            return chain;
        }
        // ResourceClosure has a composite key and no @TableId, so lambda cache is unavailable.
        List<ResourceClosure> closures = resourceClosureMapper.selectList(
                new QueryWrapper<ResourceClosure>()
                        .eq("descendant_id", node.getId())
                        .gt("depth", 0)
                        .orderByAsc("depth"));
        if (closures == null || closures.isEmpty()) {
            return chain;
        }
        List<ResourceClosure> ordered = new ArrayList<ResourceClosure>(closures);
        Collections.sort(ordered, new Comparator<ResourceClosure>() {
            @Override
            public int compare(ResourceClosure left, ResourceClosure right) {
                return Integer.compare(depthOf(left), depthOf(right));
            }
        });
        for (ResourceClosure closure : ordered) {
            if (closure.getDepth() == null || closure.getDepth() <= 0) {
                continue;
            }
            if (closure.getAncestorId() == null || closure.getAncestorId().equals(node.getId())) {
                continue;
            }
            ResourceNode ancestor = resourceNodeMapper.selectById(closure.getAncestorId());
            if (ancestor == null) {
                continue;
            }
            if (AuthzConstants.RESTRICTED.equals(ancestor.getInheritanceMode())) {
                break;
            }
            chain.add(ancestor);
        }
        return chain;
    }

    private AuthorizationDecision evaluateGovernance(Long userId, Long organizationId, String action, Space space) {
        if (isTeamSpace(space) && relationGrants(AuthzConstants.REL_OWNER, action)
                && organizationService.hasRole(userId, AuthzConstants.ROLE_CLUB_ADMIN,
                AuthzConstants.SCOPE_ORGANIZATION, organizationId)) {
            return allow(AuthorizationDecision.REASON_ALLOWED_BY_GOVERNANCE,
                    "role:" + AuthzConstants.ROLE_CLUB_ADMIN, AuthzConstants.ROLE_CLUB_ADMIN);
        }
        if (AuthzConstants.SPACE_DEPARTMENT.equals(space.getType())
                && isRealId(space.getDepartmentId())
                && leaderGrants(action)
                && organizationService.hasRole(userId, AuthzConstants.ROLE_DEPARTMENT_LEADER,
                AuthzConstants.SCOPE_DEPARTMENT, space.getDepartmentId())) {
            return allow(AuthorizationDecision.REASON_ALLOWED_BY_GOVERNANCE,
                    "role:" + AuthzConstants.ROLE_DEPARTMENT_LEADER, AuthzConstants.ROLE_DEPARTMENT_LEADER);
        }
        if (isPersonalOwner(space, userId) && relationGrants(AuthzConstants.REL_OWNER, action)) {
            return allow(AuthorizationDecision.REASON_ALLOWED_BY_SPACE_OWNER,
                    "space:" + space.getId(), AuthzConstants.REL_OWNER);
        }
        return null;
    }

    private ResourceRelation findGrantingRelation(
            List<ResourceRelation> rels,
            Long userId,
            boolean member,
            List<Long> deptIds,
            Long organizationId,
            String action) {
        if (rels == null || rels.isEmpty()) {
            return null;
        }
        ResourceRelation deptHit = null;
        ResourceRelation orgHit = null;
        for (ResourceRelation rel : rels) {
            if (!relationGrants(rel.getRelation(), action)) {
                continue;
            }
            // Direct USER grants do not require org membership (point-name share and L2 claim).
            if (AuthzConstants.SUBJECT_USER.equals(rel.getSubjectType()) && userId.equals(rel.getSubjectId())) {
                return rel;
            }
            if (!member) {
                continue;
            }
            if (deptHit == null
                    && AuthzConstants.SUBJECT_DEPARTMENT.equals(rel.getSubjectType())
                    && containsId(deptIds, rel.getSubjectId())) {
                deptHit = rel;
            }
            if (orgHit == null
                    && AuthzConstants.SUBJECT_ORGANIZATION.equals(rel.getSubjectType())
                    && organizationId.equals(rel.getSubjectId())) {
                orgHit = rel;
            }
        }
        if (deptHit != null) {
            return deptHit;
        }
        return orgHit;
    }

    private boolean hasUserRelation(List<ResourceNode> chain, Map<Long, List<ResourceRelation>> relations, Long userId) {
        for (ResourceNode node : chain) {
            List<ResourceRelation> rels = relations.get(node.getId());
            if (rels == null) {
                continue;
            }
            for (ResourceRelation rel : rels) {
                if (AuthzConstants.SUBJECT_USER.equals(rel.getSubjectType()) && userId.equals(rel.getSubjectId())) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<ResourceRelation> loadRelations(Long organizationId, List<Long> resourceIds) {
        if (resourceIds == null || resourceIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<ResourceRelation> rows = resourceRelationMapper.selectList(
                new LambdaQueryWrapper<ResourceRelation>()
                        .eq(ResourceRelation::getOrganizationId, organizationId)
                        .in(ResourceRelation::getResourceId, resourceIds)
                        .eq(ResourceRelation::getStatus, AuthzConstants.STATUS_ACTIVE));
        return rows == null ? Collections.<ResourceRelation>emptyList() : rows;
    }

    private Map<Long, List<ResourceRelation>> indexRelations(List<ResourceRelation> rows, Long organizationId) {
        Map<Long, List<ResourceRelation>> indexed = new HashMap<Long, List<ResourceRelation>>();
        if (rows == null) {
            return indexed;
        }
        Date now = new Date();
        for (ResourceRelation rel : rows) {
            if (!isEffective(rel, organizationId, now) || rel.getResourceId() == null) {
                continue;
            }
            List<ResourceRelation> bucket = indexed.get(rel.getResourceId());
            if (bucket == null) {
                bucket = new ArrayList<ResourceRelation>();
                indexed.put(rel.getResourceId(), bucket);
            }
            bucket.add(rel);
        }
        return indexed;
    }

    private boolean isEffective(ResourceRelation rel, Long organizationId, Date now) {
        if (rel == null || !organizationId.equals(rel.getOrganizationId())) {
            return false;
        }
        if (!AuthzConstants.STATUS_ACTIVE.equals(rel.getStatus())) {
            return false;
        }
        return rel.getExpiresAt() == null || rel.getExpiresAt().after(now);
    }

    private Space loadSpace(ResourceNode node, Long organizationId) {
        if (node.getSpaceId() == null) {
            return null;
        }
        Space space = spaceMapper.selectById(node.getSpaceId());
        if (space == null) {
            return null;
        }
        if (space.getOrganizationId() != null && !organizationId.equals(space.getOrganizationId())) {
            return null;
        }
        return space;
    }

    private static boolean relationGrants(String relation, String action) {
        if (AuthzConstants.REL_VIEWER.equals(relation)) {
            return AuthzConstants.ACTION_READ.equals(action);
        }
        if (AuthzConstants.REL_EDITOR.equals(relation)) {
            return AuthzConstants.ACTION_READ.equals(action)
                    || AuthzConstants.ACTION_EDIT.equals(action)
                    || AuthzConstants.ACTION_CREATE_CHILD.equals(action);
        }
        if (AuthzConstants.REL_OWNER.equals(relation)) {
            return AuthzConstants.ACTION_READ.equals(action)
                    || AuthzConstants.ACTION_EDIT.equals(action)
                    || AuthzConstants.ACTION_CREATE_CHILD.equals(action)
                    || AuthzConstants.ACTION_SHARE.equals(action)
                    || AuthzConstants.ACTION_DELETE.equals(action)
                    || AuthzConstants.ACTION_RESTORE.equals(action)
                    || AuthzConstants.ACTION_PURGE.equals(action);
        }
        return false;
    }

    private static boolean leaderGrants(String action) {
        return relationGrants(AuthzConstants.REL_OWNER, action)
                && !AuthzConstants.ACTION_PURGE.equals(action);
    }

    private static boolean supportsCreateChild(ResourceNode node) {
        return AuthzConstants.RESOURCE_SPACE_ROOT.equals(node.getType())
                || AuthzConstants.RESOURCE_FOLDER.equals(node.getType());
    }

    private static boolean isTrashGovernanceAction(String action) {
        return AuthzConstants.ACTION_RESTORE.equals(action) || AuthzConstants.ACTION_PURGE.equals(action);
    }

    private static boolean isTeamSpace(Space space) {
        return AuthzConstants.SPACE_CLUB.equals(space.getType())
                || AuthzConstants.SPACE_DEPARTMENT.equals(space.getType());
    }

    private static boolean isTeamSpacePurge(String action, Space space) {
        return AuthzConstants.ACTION_PURGE.equals(action) && isTeamSpace(space);
    }

    private static boolean isPersonalOwner(Space space, Long userId) {
        if (!AuthzConstants.SPACE_PERSONAL.equals(space.getType()) || !isRealId(userId)) {
            return false;
        }
        return isRealId(space.getOwnerUserId()) && space.getOwnerUserId().equals(userId);
    }

    private static boolean isRealId(Long id) {
        return id != null && id.longValue() != IDENTITY_NA;
    }

    private static boolean containsId(List<Long> ids, Long id) {
        if (ids == null || id == null) {
            return false;
        }
        for (Long candidate : ids) {
            if (id.equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static List<Long> idsOf(List<ResourceNode> chain) {
        List<Long> ids = new ArrayList<Long>();
        for (ResourceNode node : chain) {
            if (node.getId() != null) {
                ids.add(node.getId());
            }
        }
        return ids;
    }

    private static int depthOf(ResourceClosure closure) {
        if (closure == null || closure.getDepth() == null) {
            return Integer.MAX_VALUE;
        }
        return closure.getDepth();
    }

    private AuthorizationDecision allowRelation(boolean direct, ResourceRelation rel) {
        String source = rel.getId() != null
                ? "relation:" + rel.getId()
                : rel.getSubjectType() + ":" + rel.getSubjectId() + "@" + rel.getResourceId();
        String reason = direct
                ? AuthorizationDecision.REASON_ALLOWED_BY_DIRECT_RELATION
                : AuthorizationDecision.REASON_ALLOWED_BY_INHERITED_RELATION;
        return allow(reason, source, rel.getRelation());
    }

    private AuthorizationDecision allow(String reason, String source, String relation) {
        AuthorizationDecision decision = new AuthorizationDecision();
        decision.setAllowed(true);
        decision.setReasonCode(reason);
        decision.setMatchedSource(source);
        decision.setMatchedRelation(relation);
        return decision;
    }

    private AuthorizationDecision deny(String reason) {
        AuthorizationDecision decision = new AuthorizationDecision();
        decision.setAllowed(false);
        decision.setReasonCode(reason);
        return decision;
    }
}
