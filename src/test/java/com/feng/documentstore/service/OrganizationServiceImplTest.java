package com.feng.documentstore.service;

import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.mapper.DepartmentMapper;
import com.feng.documentstore.mapper.DepartmentMemberMapper;
import com.feng.documentstore.mapper.OrganizationMapper;
import com.feng.documentstore.mapper.OrganizationMemberMapper;
import com.feng.documentstore.mapper.ResourceNodeMapper;
import com.feng.documentstore.mapper.ResourceRelationMapper;
import com.feng.documentstore.mapper.RoleAssignmentMapper;
import com.feng.documentstore.mapper.SpaceMapper;
import com.feng.documentstore.mapper.UserMapper;
import com.feng.documentstore.model.domain.Department;
import com.feng.documentstore.model.domain.Organization;
import com.feng.documentstore.model.domain.OrganizationMember;
import com.feng.documentstore.model.domain.ResourceNode;
import com.feng.documentstore.model.domain.ResourceRelation;
import com.feng.documentstore.model.domain.Space;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.model.response.AuthorizationDecision;
import com.feng.documentstore.service.impl.AuthorizationServiceImpl;
import com.feng.documentstore.service.impl.OrganizationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrganizationServiceImplTest {

    @Mock
    private OrganizationMapper organizationMapper;
    @Mock
    private OrganizationMemberMapper organizationMemberMapper;
    @Mock
    private DepartmentMapper departmentMapper;
    @Mock
    private DepartmentMemberMapper departmentMemberMapper;
    @Mock
    private RoleAssignmentMapper roleAssignmentMapper;
    @Mock
    private ResourceRelationMapper resourceRelationMapper;
    @Mock
    private ResourceNodeMapper resourceNodeMapper;
    @Mock
    private SpaceMapper spaceMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private SpaceService spaceService;

    @InjectMocks
    private OrganizationServiceImpl organizationService;

    private static final Long ORG_ID = 10L;
    private static final Long ADMIN_ID = 1L;
    private static final Long USER_ID = 2L;
    private static final Long NON_ADMIN_ID = 3L;
    private static final Long DEPT_A = 100L;
    private static final Long DEPT_B = 101L;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(organizationService, "organizationMapper", organizationMapper);
        ReflectionTestUtils.setField(organizationService, "organizationMemberMapper", organizationMemberMapper);
        ReflectionTestUtils.setField(organizationService, "departmentMapper", departmentMapper);
        ReflectionTestUtils.setField(organizationService, "departmentMemberMapper", departmentMemberMapper);
        ReflectionTestUtils.setField(organizationService, "roleAssignmentMapper", roleAssignmentMapper);
        ReflectionTestUtils.setField(organizationService, "resourceRelationMapper", resourceRelationMapper);
        ReflectionTestUtils.setField(organizationService, "resourceNodeMapper", resourceNodeMapper);
        ReflectionTestUtils.setField(organizationService, "spaceMapper", spaceMapper);
        ReflectionTestUtils.setField(organizationService, "spaceService", spaceService);
    }

    private Organization activeOrg() {
        Organization org = new Organization();
        org.setId(ORG_ID);
        org.setStatus(AuthzConstants.STATUS_ACTIVE);
        return org;
    }

    @Test
    void addMember_nonAdmin_throwsForbidden() {
        when(organizationMapper.selectById(ORG_ID)).thenReturn(activeOrg());
        when(roleAssignmentMapper.selectCount(any(Wrapper.class))).thenReturn(0);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.addMember(ORG_ID, USER_ID, NON_ADMIN_ID));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(organizationMemberMapper, never()).insert(any(OrganizationMember.class));
    }

    @Test
    void addMember_admin_succeeds() {
        when(organizationMapper.selectById(ORG_ID)).thenReturn(activeOrg());
        when(roleAssignmentMapper.selectCount(any(Wrapper.class))).thenReturn(1);
        when(organizationMemberMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(organizationMemberMapper.insert(any(OrganizationMember.class))).thenReturn(1);

        organizationService.addMember(ORG_ID, USER_ID, ADMIN_ID);

        ArgumentCaptor<OrganizationMember> captor = ArgumentCaptor.forClass(OrganizationMember.class);
        verify(organizationMemberMapper).insert(captor.capture());
        OrganizationMember saved = captor.getValue();
        assertEquals(ORG_ID, saved.getOrganizationId());
        assertEquals(USER_ID, saved.getUserId());
        assertEquals(AuthzConstants.STATUS_ACTIVE, saved.getStatus());
        verify(spaceService).ensurePersonalSpace(ORG_ID, USER_ID);
    }

    @Test
    void assignRole_rejectsClubAdminOnDepartmentScope() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.assignRole(
                        ORG_ID,
                        USER_ID,
                        AuthzConstants.ROLE_CLUB_ADMIN,
                        AuthzConstants.SCOPE_DEPARTMENT,
                        99L,
                        ADMIN_ID));
        assertEquals(ErrorCode.CONFLICT, ex.getErrorCode());
        verify(roleAssignmentMapper, never()).insert(any());
    }

    @Test
    void addDepartmentMember_deptNotInPathOrg_throwsNotFound() {
        Long otherOrgId = 99L;
        Department dept = new Department();
        dept.setId(DEPT_A);
        dept.setOrganizationId(ORG_ID);
        dept.setStatus(AuthzConstants.STATUS_ACTIVE);
        when(departmentMapper.selectById(DEPT_A)).thenReturn(dept);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.addDepartmentMember(otherOrgId, DEPT_A, USER_ID, ADMIN_ID));
        assertEquals(ErrorCode.NOT_FOUND, ex.getErrorCode());
        verify(departmentMemberMapper, never()).insert(any());
        verify(roleAssignmentMapper, never()).selectCount(any(Wrapper.class));
    }

    @Test
    void assignRole_organizationScopeMismatch_throwsNotFound() {
        Long pathOrgId = ORG_ID;
        Long bodyScopeOrgId = 99L;

        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.assignRole(
                        pathOrgId,
                        USER_ID,
                        AuthzConstants.ROLE_CLUB_ADMIN,
                        AuthzConstants.SCOPE_ORGANIZATION,
                        bodyScopeOrgId,
                        ADMIN_ID));
        assertEquals(ErrorCode.NOT_FOUND, ex.getErrorCode());
        verify(roleAssignmentMapper, never()).insert(any());
        verify(roleAssignmentMapper, never()).selectCount(any(Wrapper.class));
    }

    @Test
    void assignRole_departmentScopeNotInPathOrg_throwsNotFound() {
        Department dept = new Department();
        dept.setId(DEPT_A);
        dept.setOrganizationId(ORG_ID);
        dept.setStatus(AuthzConstants.STATUS_ACTIVE);
        when(departmentMapper.selectById(DEPT_A)).thenReturn(dept);

        Long wrongPathOrg = 99L;
        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.assignRole(
                        wrongPathOrg,
                        USER_ID,
                        AuthzConstants.ROLE_DEPARTMENT_LEADER,
                        AuthzConstants.SCOPE_DEPARTMENT,
                        DEPT_A,
                        ADMIN_ID));
        assertEquals(ErrorCode.NOT_FOUND, ex.getErrorCode());
        verify(roleAssignmentMapper, never()).insert(any());
        verify(roleAssignmentMapper, never()).selectCount(any(Wrapper.class));
    }

    @Test
    void removeMember_deletesOrgScopedRoles() {
        when(organizationMapper.selectById(ORG_ID)).thenReturn(activeOrg());
        when(roleAssignmentMapper.selectCount(any(Wrapper.class))).thenReturn(1);

        OrganizationMember member = new OrganizationMember();
        member.setId(50L);
        member.setOrganizationId(ORG_ID);
        member.setUserId(USER_ID);
        member.setStatus(AuthzConstants.STATUS_ACTIVE);
        when(organizationMemberMapper.selectOne(any(Wrapper.class))).thenReturn(member);
        when(organizationMemberMapper.update(any(), any(Wrapper.class))).thenReturn(1);

        Department d1 = new Department();
        d1.setId(DEPT_A);
        Department d2 = new Department();
        d2.setId(DEPT_B);
        when(departmentMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(d1, d2));
        when(roleAssignmentMapper.delete(any(Wrapper.class))).thenReturn(1);

        organizationService.removeMember(ORG_ID, USER_ID, ADMIN_ID);

        // CLUB_ADMIN on org + DEPARTMENT_LEADER on org depts
        verify(roleAssignmentMapper, times(2)).delete(any(Wrapper.class));
        verify(organizationMemberMapper).update(any(), any(Wrapper.class));
    }

    @Test
    void removeMember_revokesTeamEditor_checkDeniesEdit_personalReadStillAllowed() {
        OrganizationMember member = activeMember();
        when(organizationMapper.selectById(ORG_ID)).thenReturn(activeOrg());
        when(roleAssignmentMapper.selectCount(any(Wrapper.class))).thenReturn(1);
        when(organizationMemberMapper.selectOne(any(Wrapper.class))).thenReturn(member);
        when(organizationMemberMapper.update(any(), any(Wrapper.class))).thenAnswer(invocation -> {
            member.setStatus(AuthzConstants.STATUS_LEFT);
            member.setLeftAt(new Date());
            return 1;
        });
        when(departmentMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(department(DEPT_A), department(DEPT_B)));
        when(roleAssignmentMapper.delete(any(Wrapper.class))).thenReturn(1);

        Long teamResourceId = 200L;
        Long clubResourceId = 202L;
        Long personalResourceId = 201L;
        Long teamSpaceId = 50L;
        Long clubSpaceId = 52L;
        Long personalSpaceId = 51L;
        Long teamRelationId = 9001L;
        Long clubRelationId = 9003L;
        Long personalRelationId = 9002L;
        List<ResourceRelation> relations = new ArrayList<ResourceRelation>();
        relations.add(relation(teamRelationId, teamResourceId, AuthzConstants.REL_EDITOR));
        relations.add(relation(clubRelationId, clubResourceId, AuthzConstants.REL_EDITOR));
        relations.add(relation(personalRelationId, personalResourceId, AuthzConstants.REL_OWNER));
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenAnswer(invocation -> activeRelations(relations));
        when(resourceRelationMapper.update(isNull(), any(Wrapper.class))).thenAnswer(invocation -> {
            @SuppressWarnings("rawtypes")
            AbstractWrapper update = (AbstractWrapper) invocation.getArgument(1);
            update.getSqlSegment();
            Map<String, Object> params = update.getParamNameValuePairs();
            assertTrue(update.getSqlSet().contains("revoked_at"));
            assertTrue(paramsContain(params, AuthzConstants.STATUS_REVOKED));
            assertTrue(paramsContain(params, teamRelationId));
            assertTrue(paramsContain(params, clubRelationId));
            assertFalse(paramsContain(params, personalRelationId));
            assertTrue(containsDate(params));
            markRevoked(relations, params);
            return 1;
        });

        ResourceNode teamNode = resource(teamResourceId, teamSpaceId);
        ResourceNode clubNode = resource(clubResourceId, clubSpaceId);
        ResourceNode personalNode = resource(personalResourceId, personalSpaceId);
        when(resourceNodeMapper.selectBatchIds(any())).thenReturn(Arrays.asList(teamNode, clubNode, personalNode));
        when(resourceNodeMapper.selectById(teamResourceId)).thenReturn(teamNode);
        when(resourceNodeMapper.selectById(personalResourceId)).thenReturn(personalNode);
        Space departmentSpace = space(teamSpaceId, AuthzConstants.SPACE_DEPARTMENT, 0L, DEPT_A);
        Space clubSpace = space(clubSpaceId, AuthzConstants.SPACE_CLUB, 0L, 0L);
        Space personalSpace = space(personalSpaceId, AuthzConstants.SPACE_PERSONAL, USER_ID, 0L);
        when(spaceMapper.selectBatchIds(any())).thenReturn(Arrays.asList(departmentSpace, clubSpace, personalSpace));
        when(spaceMapper.selectById(teamSpaceId)).thenReturn(departmentSpace);
        when(spaceMapper.selectById(personalSpaceId)).thenReturn(personalSpace);
        User user = new User();
        user.setId(USER_ID);
        user.setStatus(AuthzConstants.STATUS_ACTIVE);
        when(userMapper.selectById(USER_ID)).thenReturn(user);

        organizationService.removeMember(ORG_ID, USER_ID, ADMIN_ID);

        assertEquals(AuthzConstants.STATUS_REVOKED, relations.get(0).getStatus());
        assertNotNull(relations.get(0).getRevokedAt());
        assertEquals(AuthzConstants.STATUS_REVOKED, relations.get(1).getStatus());
        assertEquals(AuthzConstants.STATUS_ACTIVE, relations.get(2).getStatus());
        assertLeftDepartments(DEPT_A, DEPT_B);
        assertEquals(AuthzConstants.STATUS_LEFT, member.getStatus());
        assertFalse(organizationService.isActiveOrgMember(ORG_ID, USER_ID));

        AuthorizationServiceImpl authorizationService = authorizationService();
        AuthorizationDecision edit = authorizationService.check(
                USER_ID, ORG_ID, teamResourceId, AuthzConstants.ACTION_EDIT);
        assertFalse(edit.isAllowed());
        assertEquals(AuthorizationDecision.REASON_MEMBERSHIP_INACTIVE, edit.getReasonCode());

        AuthorizationDecision read = authorizationService.check(
                USER_ID, ORG_ID, personalResourceId, AuthzConstants.ACTION_READ);
        assertTrue(read.isAllowed());
        assertEquals(AuthzConstants.REL_OWNER, read.getMatchedRelation());
    }

    @Test
    void removeMember_alreadyLeft_stillLeavesDepartmentsAndRevokesTeamRelations() {
        OrganizationMember member = activeMember();
        member.setStatus(AuthzConstants.STATUS_LEFT);
        when(organizationMapper.selectById(ORG_ID)).thenReturn(activeOrg());
        when(roleAssignmentMapper.selectCount(any(Wrapper.class))).thenReturn(1);
        when(organizationMemberMapper.selectOne(any(Wrapper.class))).thenReturn(member);
        when(departmentMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(department(DEPT_A)));
        when(roleAssignmentMapper.delete(any(Wrapper.class))).thenReturn(1);

        Long teamResourceId = 200L;
        Long teamSpaceId = 50L;
        Long teamRelationId = 9001L;
        ResourceRelation teamRel = relation(teamRelationId, teamResourceId, AuthzConstants.REL_EDITOR);
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(teamRel));
        when(resourceNodeMapper.selectBatchIds(any())).thenReturn(
                Collections.singletonList(resource(teamResourceId, teamSpaceId)));
        when(spaceMapper.selectBatchIds(any())).thenReturn(Collections.singletonList(
                space(teamSpaceId, AuthzConstants.SPACE_DEPARTMENT, 0L, DEPT_A)));
        when(resourceRelationMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);
        when(departmentMemberMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);

        organizationService.removeMember(ORG_ID, USER_ID, ADMIN_ID);

        verify(organizationMemberMapper, never()).update(any(), any(Wrapper.class));
        ArgumentCaptor<Wrapper> relCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(resourceRelationMapper).update(isNull(), relCaptor.capture());
        @SuppressWarnings("rawtypes")
        AbstractWrapper relUpdate = (AbstractWrapper) relCaptor.getValue();
        relUpdate.getSqlSegment();
        assertTrue(paramsContain(relUpdate.getParamNameValuePairs(), AuthzConstants.STATUS_REVOKED));
        assertTrue(paramsContain(relUpdate.getParamNameValuePairs(), teamRelationId));
        assertTrue(relUpdate.getSqlSet().contains("revoked_at"));
        assertLeftDepartments(DEPT_A);
    }

    @Test
    void addMember_nonActiveOrg_throwsNotFound() {
        Organization org = new Organization();
        org.setId(ORG_ID);
        org.setStatus(AuthzConstants.STATUS_DISABLED);
        when(organizationMapper.selectById(ORG_ID)).thenReturn(org);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.addMember(ORG_ID, USER_ID, ADMIN_ID));
        assertEquals(ErrorCode.NOT_FOUND, ex.getErrorCode());
        verify(organizationMemberMapper, never()).insert(any(OrganizationMember.class));
        verify(roleAssignmentMapper, never()).selectCount(any(Wrapper.class));
    }

    private OrganizationMember activeMember() {
        OrganizationMember member = new OrganizationMember();
        member.setId(50L);
        member.setOrganizationId(ORG_ID);
        member.setUserId(USER_ID);
        member.setStatus(AuthzConstants.STATUS_ACTIVE);
        return member;
    }

    private Department department(Long id) {
        Department dept = new Department();
        dept.setId(id);
        dept.setOrganizationId(ORG_ID);
        dept.setStatus(AuthzConstants.STATUS_ACTIVE);
        return dept;
    }

    private ResourceRelation relation(Long id, Long resourceId, String rel) {
        ResourceRelation relation = new ResourceRelation();
        relation.setId(id);
        relation.setOrganizationId(ORG_ID);
        relation.setResourceId(resourceId);
        relation.setSubjectType(AuthzConstants.SUBJECT_USER);
        relation.setSubjectId(USER_ID);
        relation.setRelation(rel);
        relation.setStatus(AuthzConstants.STATUS_ACTIVE);
        return relation;
    }

    private ResourceNode resource(Long id, Long spaceId) {
        ResourceNode node = new ResourceNode();
        node.setId(id);
        node.setOrganizationId(ORG_ID);
        node.setSpaceId(spaceId);
        node.setType(AuthzConstants.RESOURCE_DOCUMENT);
        node.setInheritanceMode(AuthzConstants.RESTRICTED);
        node.setStatus(AuthzConstants.STATUS_ACTIVE);
        return node;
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

    private AuthorizationServiceImpl authorizationService() {
        AuthorizationServiceImpl authorizationService = new AuthorizationServiceImpl();
        ReflectionTestUtils.setField(authorizationService, "userMapper", userMapper);
        ReflectionTestUtils.setField(authorizationService, "resourceNodeMapper", resourceNodeMapper);
        ReflectionTestUtils.setField(authorizationService, "resourceRelationMapper", resourceRelationMapper);
        ReflectionTestUtils.setField(authorizationService, "spaceMapper", spaceMapper);
        ReflectionTestUtils.setField(authorizationService, "organizationService", organizationService);
        return authorizationService;
    }

    private void assertLeftDepartments(Long... deptIds) {
        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(departmentMemberMapper).update(isNull(), captor.capture());
        @SuppressWarnings("rawtypes")
        AbstractWrapper update = (AbstractWrapper) captor.getValue();
        update.getSqlSegment();
        assertTrue(update.getSqlSet().contains("status"));
        assertTrue(update.getSqlSet().contains("left_at"));
        Map<String, Object> params = update.getParamNameValuePairs();
        assertTrue(paramsContain(params, AuthzConstants.STATUS_LEFT));
        assertTrue(paramsContain(params, USER_ID));
        assertTrue(containsDate(params));
        for (Long deptId : deptIds) {
            assertTrue(paramsContain(params, deptId));
        }
    }

    private static List<ResourceRelation> activeRelations(List<ResourceRelation> relations) {
        List<ResourceRelation> active = new ArrayList<ResourceRelation>();
        for (ResourceRelation rel : relations) {
            if (AuthzConstants.STATUS_ACTIVE.equals(rel.getStatus())) {
                active.add(rel);
            }
        }
        return active;
    }

    private static void markRevoked(List<ResourceRelation> relations, Map<String, Object> params) {
        for (ResourceRelation rel : relations) {
            if (paramsContain(params, rel.getId())) {
                rel.setStatus(AuthzConstants.STATUS_REVOKED);
                rel.setRevokedAt(new Date());
            }
        }
    }

    private static boolean paramsContain(Map<String, Object> params, Object expected) {
        if (params == null) {
            return false;
        }
        for (Object value : params.values()) {
            if (expected == null ? value == null : expected.equals(value)) {
                return true;
            }
            if (expected != null && value instanceof Collection && ((Collection<?>) value).contains(expected)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsDate(Map<String, Object> params) {
        if (params == null) {
            return false;
        }
        for (Object value : params.values()) {
            if (value instanceof Date) {
                return true;
            }
        }
        return false;
    }
}
