package com.feng.documentstore.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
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
import com.feng.documentstore.service.impl.AuthorizationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthorizationServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private ResourceNodeMapper resourceNodeMapper;
    @Mock
    private ResourceClosureMapper resourceClosureMapper;
    @Mock
    private ResourceRelationMapper resourceRelationMapper;
    @Mock
    private SpaceMapper spaceMapper;
    @Mock
    private OrganizationService organizationService;
    @Mock
    private AuditService auditService;

    @InjectMocks
    private AuthorizationServiceImpl authorizationService;

    private static final Long ORG_ID = 10L;
    private static final Long USER_ID = 2L;
    private static final Long OTHER_USER_ID = 9L;
    private static final Long DEPT_ID = 100L;
    private static final Long SPACE_ID = 50L;
    private static final Long OTHER_SPACE_ID = 51L;
    private static final Long RESOURCE_ID = 200L;
    private static final Long OTHER_RESOURCE_ID = 201L;
    private static final Long PARENT_ID = 150L;
    private static final Long GRANDPARENT_ID = 140L;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(authorizationService, "userMapper", userMapper);
        ReflectionTestUtils.setField(authorizationService, "resourceNodeMapper", resourceNodeMapper);
        ReflectionTestUtils.setField(authorizationService, "resourceClosureMapper", resourceClosureMapper);
        ReflectionTestUtils.setField(authorizationService, "resourceRelationMapper", resourceRelationMapper);
        ReflectionTestUtils.setField(authorizationService, "spaceMapper", spaceMapper);
        ReflectionTestUtils.setField(authorizationService, "organizationService", organizationService);
        ReflectionTestUtils.setField(authorizationService, "auditService", auditService);
    }

    @Test
    void nonMember_withoutDirectRelation_denies() {
        stubActiveUser();
        stubMember(false);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(personalSpace(OTHER_USER_ID));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        AuthorizationDecision decision = check(RESOURCE_ID, AuthzConstants.ACTION_READ);

        assertFalse(decision.isAllowed());
        assertEquals(AuthorizationDecision.REASON_MEMBERSHIP_INACTIVE, decision.getReasonCode());
    }

    @Test
    void personalOwner_allowsReadEditShareDelete() {
        stubActiveUser();
        stubMember(true);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(personalSpace(USER_ID));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9001L, RESOURCE_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_OWNER)));

        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_READ, AuthzConstants.REL_OWNER);
        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_EDIT, AuthzConstants.REL_OWNER);
        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_SHARE, AuthzConstants.REL_OWNER);
        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_DELETE, AuthzConstants.REL_OWNER);
    }

    @Test
    void departmentViewer_allowsReadDeniesEdit() {
        stubActiveUser();
        stubMember(true);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        when(organizationService.listActiveDepartmentIds(ORG_ID, USER_ID))
                .thenReturn(Collections.singletonList(DEPT_ID));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9002L, RESOURCE_ID, AuthzConstants.SUBJECT_DEPARTMENT, DEPT_ID, AuthzConstants.REL_VIEWER)));

        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_READ, AuthzConstants.REL_VIEWER);
        AuthorizationDecision edit = check(RESOURCE_ID, AuthzConstants.ACTION_EDIT);
        assertFalse(edit.isAllowed());
    }

    @Test
    void inheritChild_parentEditor_allowsEdit() {
        stubActiveUser();
        stubMember(true);
        ResourceNode child = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.INHERIT, AuthzConstants.STATUS_ACTIVE);
        child.setParentId(null);
        ResourceNode parent = node(PARENT_ID, SPACE_ID, AuthzConstants.RESOURCE_FOLDER,
                AuthzConstants.INHERIT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(any())).thenAnswer(invocation -> {
            Object id = invocation.getArgument(0);
            if (RESOURCE_ID.equals(id)) {
                return child;
            }
            if (PARENT_ID.equals(id)) {
                return parent;
            }
            return null;
        });
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        when(resourceClosureMapper.selectList(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(closure(PARENT_ID, RESOURCE_ID, 1)));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9003L, PARENT_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_EDITOR)));

        AuthorizationDecision edit = check(RESOURCE_ID, AuthzConstants.ACTION_EDIT);
        assertTrue(edit.isAllowed());
        assertEquals(AuthzConstants.REL_EDITOR, edit.getMatchedRelation());
        assertEquals(AuthorizationDecision.REASON_ALLOWED_BY_INHERITED_RELATION, edit.getReasonCode());
    }

    @Test
    void restrictedChild_withoutDirectRelation_deniesDespiteParent() {
        stubActiveUser();
        stubMember(true);
        ResourceNode child = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        child.setParentId(PARENT_ID);
        ResourceNode parent = node(PARENT_ID, SPACE_ID, AuthzConstants.RESOURCE_FOLDER,
                AuthzConstants.INHERIT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(any())).thenAnswer(invocation -> {
            Object id = invocation.getArgument(0);
            if (RESOURCE_ID.equals(id)) {
                return child;
            }
            if (PARENT_ID.equals(id)) {
                return parent;
            }
            return null;
        });
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        lenient().when(resourceClosureMapper.selectList(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(closure(PARENT_ID, RESOURCE_ID, 1)));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9004L, PARENT_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_EDITOR)));

        AuthorizationDecision edit = check(RESOURCE_ID, AuthzConstants.ACTION_EDIT);
        assertFalse(edit.isAllowed());
    }

    @Test
    void clubAdmin_departmentShareAllowed_otherPersonalReadDenied() {
        stubActiveUser();
        stubMember(true);
        ResourceNode deptNode = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        ResourceNode personalNode = node(OTHER_RESOURCE_ID, OTHER_SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(any())).thenAnswer(invocation -> {
            Object id = invocation.getArgument(0);
            if (RESOURCE_ID.equals(id)) {
                return deptNode;
            }
            if (OTHER_RESOURCE_ID.equals(id)) {
                return personalNode;
            }
            return null;
        });
        when(spaceMapper.selectById(any())).thenAnswer(invocation -> {
            Object id = invocation.getArgument(0);
            if (SPACE_ID.equals(id)) {
                return departmentSpace(DEPT_ID);
            }
            if (OTHER_SPACE_ID.equals(id)) {
                return space(OTHER_SPACE_ID, AuthzConstants.SPACE_PERSONAL, OTHER_USER_ID, 0L);
            }
            return null;
        });
        when(organizationService.hasRole(USER_ID, AuthzConstants.ROLE_CLUB_ADMIN,
                AuthzConstants.SCOPE_ORGANIZATION, ORG_ID)).thenReturn(true);
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        AuthorizationDecision share = check(RESOURCE_ID, AuthzConstants.ACTION_SHARE);
        assertTrue(share.isAllowed());
        assertEquals(AuthzConstants.ROLE_CLUB_ADMIN, share.getMatchedRelation());

        AuthorizationDecision purge = check(RESOURCE_ID, AuthzConstants.ACTION_PURGE);
        assertTrue(purge.isAllowed());

        AuthorizationDecision read = check(OTHER_RESOURCE_ID, AuthzConstants.ACTION_READ);
        assertFalse(read.isAllowed());
    }

    @Test
    void trashedResource_deniesOrdinaryRead() {
        stubActiveUser();
        stubMember(true);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_TRASHED);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(personalSpace(USER_ID));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9005L, RESOURCE_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_OWNER)));

        AuthorizationDecision read = check(RESOURCE_ID, AuthzConstants.ACTION_READ);
        assertFalse(read.isAllowed());
        assertEquals(AuthorizationDecision.REASON_RESOURCE_TRASHED, read.getReasonCode());

        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_EDIT).isAllowed());
        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_SHARE).isAllowed());
        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_DELETE).isAllowed());
        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_RESTORE, AuthzConstants.REL_OWNER);
        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_PURGE, AuthzConstants.REL_OWNER);
    }

    /**
     * Regression: a direct USER relation (ACL share or L2 claim) allows the action
     * without org membership. Department and governance paths still require membership.
     */
    @Test
    void nonMember_withDirectUserViewer_allowsRead() {
        stubActiveUser();
        stubMember(false);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(personalSpace(OTHER_USER_ID));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9006L, RESOURCE_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_VIEWER)));

        assertTrue(authorizationService.can(USER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_READ));
        AuthorizationDecision read = check(RESOURCE_ID, AuthzConstants.ACTION_READ);
        assertTrue(read.isAllowed());
        assertEquals(AuthzConstants.REL_VIEWER, read.getMatchedRelation());
        assertEquals(AuthorizationDecision.REASON_ALLOWED_BY_DIRECT_RELATION, read.getReasonCode());
        assertFalse(authorizationService.can(USER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_EDIT));
    }

    @Test
    void purgedResource_deniesEvenOwner() {
        stubActiveUser();
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_PURGED);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        lenient().when(spaceMapper.selectById(SPACE_ID)).thenReturn(personalSpace(USER_ID));
        lenient().when(organizationService.isActiveOrgMember(ORG_ID, USER_ID)).thenReturn(true);
        lenient().when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9007L, RESOURCE_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_OWNER)));

        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_READ).isAllowed());
        assertEquals(AuthorizationDecision.REASON_RESOURCE_PURGED,
                check(RESOURCE_ID, AuthzConstants.ACTION_PURGE).getReasonCode());
    }

    @Test
    void createChild_deniedOnFile_allowedOnFolder() {
        stubActiveUser();
        stubMember(true);
        ResourceNode file = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_FILE,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        ResourceNode folder = node(OTHER_RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_FOLDER,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(any())).thenAnswer(invocation -> {
            Object id = invocation.getArgument(0);
            if (RESOURCE_ID.equals(id)) {
                return file;
            }
            if (OTHER_RESOURCE_ID.equals(id)) {
                return folder;
            }
            return null;
        });
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                relation(9010L, RESOURCE_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_EDITOR),
                relation(9011L, OTHER_RESOURCE_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_EDITOR)));

        AuthorizationDecision onFile = check(RESOURCE_ID, AuthzConstants.ACTION_CREATE_CHILD);
        assertFalse(onFile.isAllowed());
        assertEquals(AuthorizationDecision.REASON_ACTION_NOT_APPLICABLE, onFile.getReasonCode());
        assertAllowed(OTHER_RESOURCE_ID, AuthzConstants.ACTION_CREATE_CHILD, AuthzConstants.REL_EDITOR);
    }

    @Test
    void inheritChild_doesNotUseRestrictedAncestorOrAbove() {
        stubActiveUser();
        stubMember(true);
        ResourceNode child = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.INHERIT, AuthzConstants.STATUS_ACTIVE);
        ResourceNode parent = node(PARENT_ID, SPACE_ID, AuthzConstants.RESOURCE_FOLDER,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        ResourceNode grandparent = node(GRANDPARENT_ID, SPACE_ID, AuthzConstants.RESOURCE_SPACE_ROOT,
                AuthzConstants.INHERIT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(any())).thenAnswer(invocation -> {
            Object id = invocation.getArgument(0);
            if (RESOURCE_ID.equals(id)) {
                return child;
            }
            if (PARENT_ID.equals(id)) {
                return parent;
            }
            if (GRANDPARENT_ID.equals(id)) {
                return grandparent;
            }
            return null;
        });
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        when(resourceClosureMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                closure(GRANDPARENT_ID, RESOURCE_ID, 2),
                closure(PARENT_ID, RESOURCE_ID, 1)));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                relation(9020L, PARENT_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_EDITOR),
                relation(9021L, GRANDPARENT_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_OWNER)));

        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_EDIT).isAllowed());
    }

    @Test
    void departmentOwnerRelation_deniesPurge_clubAdminAllowsPurge() {
        User owner = new User();
        owner.setId(USER_ID);
        owner.setStatus(AuthzConstants.STATUS_ACTIVE);
        User admin = new User();
        admin.setId(OTHER_USER_ID);
        admin.setStatus(AuthzConstants.STATUS_ACTIVE);
        when(userMapper.selectById(any())).thenAnswer(invocation -> {
            Object id = invocation.getArgument(0);
            if (USER_ID.equals(id)) {
                return owner;
            }
            if (OTHER_USER_ID.equals(id)) {
                return admin;
            }
            return null;
        });
        when(organizationService.isActiveOrgMember(eq(ORG_ID), any())).thenReturn(true);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        lenient().when(organizationService.hasRole(OTHER_USER_ID, AuthzConstants.ROLE_CLUB_ADMIN,
                AuthzConstants.SCOPE_ORGANIZATION, ORG_ID)).thenReturn(true);
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9040L, RESOURCE_ID, AuthzConstants.SUBJECT_USER, USER_ID, AuthzConstants.REL_OWNER)));

        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_PURGE).isAllowed());

        AuthorizationDecision adminPurge = authorizationService.check(
                OTHER_USER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_PURGE);
        assertTrue(adminPurge.isAllowed());
        assertEquals(AuthzConstants.ROLE_CLUB_ADMIN, adminPurge.getMatchedRelation());
    }

    @Test
    void departmentLeader_allowsDeleteDeniesPurge() {
        stubActiveUser();
        stubMember(true);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_FOLDER,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        lenient().when(organizationService.hasRole(USER_ID, AuthzConstants.ROLE_DEPARTMENT_LEADER,
                AuthzConstants.SCOPE_DEPARTMENT, DEPT_ID)).thenReturn(true);
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        assertAllowed(RESOURCE_ID, AuthzConstants.ACTION_DELETE, AuthzConstants.ROLE_DEPARTMENT_LEADER);
        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_PURGE).isAllowed());
    }

    @Test
    void personalSpace_ownerSentinelZero_doesNotGrant() {
        stubActiveUser();
        stubMember(true);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(personalSpace(0L));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_READ).isAllowed());
    }

    @Test
    void nonMember_departmentRelation_doesNotGrant() {
        stubActiveUser();
        stubMember(false);
        ResourceNode node = node(RESOURCE_ID, SPACE_ID, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.RESTRICTED, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(departmentSpace(DEPT_ID));
        lenient().when(organizationService.listActiveDepartmentIds(ORG_ID, USER_ID))
                .thenReturn(Collections.singletonList(DEPT_ID));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                relation(9030L, RESOURCE_ID, AuthzConstants.SUBJECT_DEPARTMENT, DEPT_ID, AuthzConstants.REL_VIEWER)));

        assertFalse(check(RESOURCE_ID, AuthzConstants.ACTION_READ).isAllowed());
    }

    private AuthorizationDecision check(Long resourceId, String action) {
        return authorizationService.check(USER_ID, ORG_ID, resourceId, action);
    }

    private void assertAllowed(Long resourceId, String action, String relation) {
        AuthorizationDecision decision = check(resourceId, action);
        assertTrue(decision.isAllowed(), action);
        assertEquals(relation, decision.getMatchedRelation());
    }

    private void stubActiveUser() {
        User user = new User();
        user.setId(USER_ID);
        user.setStatus(AuthzConstants.STATUS_ACTIVE);
        when(userMapper.selectById(USER_ID)).thenReturn(user);
    }

    private void stubMember(boolean member) {
        when(organizationService.isActiveOrgMember(ORG_ID, USER_ID)).thenReturn(member);
    }

    private Space personalSpace(Long ownerUserId) {
        return space(SPACE_ID, AuthzConstants.SPACE_PERSONAL, ownerUserId, 0L);
    }

    private Space departmentSpace(Long departmentId) {
        return space(SPACE_ID, AuthzConstants.SPACE_DEPARTMENT, 0L, departmentId);
    }

    private Space space(Long id, String type, Long ownerUserId, Long departmentId) {
        Space space = new Space();
        space.setId(id);
        space.setOrganizationId(ORG_ID);
        space.setType(type);
        space.setOwnerUserId(ownerUserId);
        space.setDepartmentId(departmentId);
        space.setStatus(AuthzConstants.STATUS_ACTIVE);
        return space;
    }

    private ResourceNode node(Long id, Long spaceId, String type, String inheritance, String status) {
        ResourceNode node = new ResourceNode();
        node.setId(id);
        node.setOrganizationId(ORG_ID);
        node.setSpaceId(spaceId);
        node.setType(type);
        node.setInheritanceMode(inheritance);
        node.setStatus(status);
        node.setParentId(null);
        return node;
    }

    private ResourceRelation relation(Long id, Long resourceId, String subjectType, Long subjectId, String rel) {
        ResourceRelation relation = new ResourceRelation();
        relation.setId(id);
        relation.setOrganizationId(ORG_ID);
        relation.setResourceId(resourceId);
        relation.setSubjectType(subjectType);
        relation.setSubjectId(subjectId);
        relation.setRelation(rel);
        relation.setStatus(AuthzConstants.STATUS_ACTIVE);
        return relation;
    }

    private ResourceClosure closure(Long ancestorId, Long descendantId, int depth) {
        ResourceClosure closure = new ResourceClosure();
        closure.setAncestorId(ancestorId);
        closure.setDescendantId(descendantId);
        closure.setDepth(depth);
        return closure;
    }
}
