package com.feng.documentstore.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.mapper.DepartmentMapper;
import com.feng.documentstore.mapper.DepartmentMemberMapper;
import com.feng.documentstore.mapper.OrganizationMapper;
import com.feng.documentstore.mapper.OrganizationMemberMapper;
import com.feng.documentstore.mapper.RoleAssignmentMapper;
import com.feng.documentstore.model.domain.Department;
import com.feng.documentstore.model.domain.Organization;
import com.feng.documentstore.model.domain.OrganizationMember;
import com.feng.documentstore.service.impl.OrganizationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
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
}
