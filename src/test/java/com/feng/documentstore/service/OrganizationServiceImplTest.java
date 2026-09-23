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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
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

    @InjectMocks
    private OrganizationServiceImpl organizationService;

    private static final Long ORG_ID = 10L;
    private static final Long ADMIN_ID = 1L;
    private static final Long USER_ID = 2L;
    private static final Long NON_ADMIN_ID = 3L;

    @BeforeEach
    void setUp() {
        // ensure mocks wired if InjectMocks misses field names
        ReflectionTestUtils.setField(organizationService, "organizationMapper", organizationMapper);
        ReflectionTestUtils.setField(organizationService, "organizationMemberMapper", organizationMemberMapper);
        ReflectionTestUtils.setField(organizationService, "departmentMapper", departmentMapper);
        ReflectionTestUtils.setField(organizationService, "departmentMemberMapper", departmentMemberMapper);
        ReflectionTestUtils.setField(organizationService, "roleAssignmentMapper", roleAssignmentMapper);
    }

    @Test
    void addMember_nonAdmin_throwsForbidden() {
        Organization org = new Organization();
        org.setId(ORG_ID);
        when(organizationMapper.selectById(ORG_ID)).thenReturn(org);
        when(roleAssignmentMapper.selectCount(any(Wrapper.class))).thenReturn(0);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.addMember(ORG_ID, USER_ID, NON_ADMIN_ID));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(organizationMemberMapper, never()).insert(any(OrganizationMember.class));
    }

    @Test
    void addMember_admin_succeeds() {
        Organization org = new Organization();
        org.setId(ORG_ID);
        when(organizationMapper.selectById(ORG_ID)).thenReturn(org);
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
    }

    @Test
    void assignRole_rejectsClubAdminOnDepartmentScope() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> organizationService.assignRole(
                        USER_ID,
                        AuthzConstants.ROLE_CLUB_ADMIN,
                        AuthzConstants.SCOPE_DEPARTMENT,
                        99L,
                        ADMIN_ID));
        assertEquals(ErrorCode.CONFLICT, ex.getErrorCode());
        verify(roleAssignmentMapper, never()).insert(any());
    }
}
