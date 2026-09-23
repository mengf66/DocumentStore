package com.feng.documentstore.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.mapper.ResourceClosureMapper;
import com.feng.documentstore.mapper.ResourceNodeMapper;
import com.feng.documentstore.mapper.ResourceRelationMapper;
import com.feng.documentstore.mapper.SpaceMapper;
import com.feng.documentstore.model.domain.ResourceClosure;
import com.feng.documentstore.model.domain.ResourceNode;
import com.feng.documentstore.model.domain.ResourceRelation;
import com.feng.documentstore.model.domain.Space;
import com.feng.documentstore.service.impl.SpaceServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpaceServiceImplTest {

    @Mock
    private SpaceMapper spaceMapper;
    @Mock
    private ResourceNodeMapper resourceNodeMapper;
    @Mock
    private ResourceClosureMapper resourceClosureMapper;
    @Mock
    private ResourceRelationMapper resourceRelationMapper;

    @InjectMocks
    private SpaceServiceImpl spaceService;

    private static final Long ORG_ID = 10L;
    private static final Long USER_ID = 2L;
    private static final Long DEPT_ID = 100L;
    private static final Long SPACE_ID = 1000L;
    private static final Long ROOT_ID = 2000L;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(spaceService, "spaceMapper", spaceMapper);
        ReflectionTestUtils.setField(spaceService, "resourceNodeMapper", resourceNodeMapper);
        ReflectionTestUtils.setField(spaceService, "resourceClosureMapper", resourceClosureMapper);
        ReflectionTestUtils.setField(spaceService, "resourceRelationMapper", resourceRelationMapper);
    }

    @Test
    void ensurePersonalSpace_secondCall_doesNotInsertAgain() {
        Space existing = new Space();
        existing.setId(SPACE_ID);
        existing.setOrganizationId(ORG_ID);
        existing.setType(AuthzConstants.SPACE_PERSONAL);
        existing.setOwnerUserId(USER_ID);

        // first call: not found; second call: found
        when(spaceMapper.selectOne(any(Wrapper.class)))
                .thenReturn(null)
                .thenReturn(existing);

        stubBootstrapInserts();

        spaceService.ensurePersonalSpace(ORG_ID, USER_ID);
        spaceService.ensurePersonalSpace(ORG_ID, USER_ID);

        verify(spaceMapper, times(1)).insert(any(Space.class));
        verify(resourceNodeMapper, times(1)).insert(any(ResourceNode.class));
        verify(resourceClosureMapper, times(1)).insert(any(ResourceClosure.class));
        verify(resourceRelationMapper, times(1)).insert(any(ResourceRelation.class));
        verify(spaceMapper, times(1)).updateById(any(Space.class));
    }

    @Test
    void ensurePersonalSpace_firstCall_writesOwnerRelationAndSelfClosure() {
        when(spaceMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        stubBootstrapInserts();

        spaceService.ensurePersonalSpace(ORG_ID, USER_ID);

        ArgumentCaptor<ResourceRelation> relCaptor = ArgumentCaptor.forClass(ResourceRelation.class);
        verify(resourceRelationMapper).insert(relCaptor.capture());
        ResourceRelation rel = relCaptor.getValue();
        assertEquals(ORG_ID, rel.getOrganizationId());
        assertEquals(ROOT_ID, rel.getResourceId());
        assertEquals(AuthzConstants.SUBJECT_USER, rel.getSubjectType());
        assertEquals(USER_ID, rel.getSubjectId());
        assertEquals(AuthzConstants.REL_OWNER, rel.getRelation());
        assertEquals(AuthzConstants.GRANT_SOURCE_SPACE_INITIALIZATION, rel.getGrantSource());
        assertEquals(AuthzConstants.STATUS_ACTIVE, rel.getStatus());

        ArgumentCaptor<ResourceClosure> closureCaptor = ArgumentCaptor.forClass(ResourceClosure.class);
        verify(resourceClosureMapper).insert(closureCaptor.capture());
        ResourceClosure closure = closureCaptor.getValue();
        assertEquals(ROOT_ID, closure.getAncestorId());
        assertEquals(ROOT_ID, closure.getDescendantId());
        assertEquals(0, closure.getDepth());

        ArgumentCaptor<ResourceNode> nodeCaptor = ArgumentCaptor.forClass(ResourceNode.class);
        verify(resourceNodeMapper).insert(nodeCaptor.capture());
        ResourceNode root = nodeCaptor.getValue();
        assertEquals(AuthzConstants.RESOURCE_SPACE_ROOT, root.getType());
        assertEquals(AuthzConstants.INHERIT, root.getInheritanceMode());
        assertEquals(AuthzConstants.STATUS_ACTIVE, root.getStatus());
        assertNull(root.getParentId());
    }

    @Test
    void ensureClubSpace_writesOrganizationViewer() {
        when(spaceMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        stubBootstrapInserts();

        spaceService.ensureClubSpace(ORG_ID);

        ArgumentCaptor<ResourceRelation> relCaptor = ArgumentCaptor.forClass(ResourceRelation.class);
        verify(resourceRelationMapper).insert(relCaptor.capture());
        ResourceRelation rel = relCaptor.getValue();
        assertEquals(AuthzConstants.SUBJECT_ORGANIZATION, rel.getSubjectType());
        assertEquals(ORG_ID, rel.getSubjectId());
        assertEquals(AuthzConstants.REL_VIEWER, rel.getRelation());
        assertEquals(AuthzConstants.GRANT_SOURCE_SPACE_INITIALIZATION, rel.getGrantSource());
    }

    @Test
    void ensureDepartmentSpace_secondCall_noOp() {
        Space existing = new Space();
        existing.setId(SPACE_ID);
        existing.setType(AuthzConstants.SPACE_DEPARTMENT);
        existing.setDepartmentId(DEPT_ID);
        when(spaceMapper.selectOne(any(Wrapper.class))).thenReturn(existing);

        spaceService.ensureDepartmentSpace(ORG_ID, DEPT_ID);

        verify(spaceMapper, never()).insert(any(Space.class));
        verify(resourceNodeMapper, never()).insert(any(ResourceNode.class));
        verify(resourceClosureMapper, never()).insert(any(ResourceClosure.class));
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
    }

    @Test
    void ensurePersonalSpace_duplicateKeyOnInsert_isNoOp() {
        when(spaceMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(spaceMapper.insert(any(Space.class)))
                .thenThrow(new DuplicateKeyException("uk_space_identity"));

        spaceService.ensurePersonalSpace(ORG_ID, USER_ID);

        verify(spaceMapper, times(1)).insert(any(Space.class));
        verify(resourceNodeMapper, never()).insert(any(ResourceNode.class));
        verify(resourceClosureMapper, never()).insert(any(ResourceClosure.class));
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
        verify(spaceMapper, never()).updateById(any(Space.class));
    }

    @Test
    void ensurePersonalSpace_storesDepartmentIdSentinelZero() {
        when(spaceMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        stubBootstrapInserts();

        spaceService.ensurePersonalSpace(ORG_ID, USER_ID);

        ArgumentCaptor<Space> spaceCaptor = ArgumentCaptor.forClass(Space.class);
        verify(spaceMapper).insert(spaceCaptor.capture());
        Space saved = spaceCaptor.getValue();
        assertEquals(USER_ID, saved.getOwnerUserId());
        assertEquals(SpaceServiceImpl.IDENTITY_NA, saved.getDepartmentId());
    }

    @Test
    void ensureClubSpace_withCreatedBy_setsRootCreatedBy() {
        when(spaceMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        stubBootstrapInserts();

        spaceService.ensureClubSpace(ORG_ID, USER_ID);

        ArgumentCaptor<ResourceNode> nodeCaptor = ArgumentCaptor.forClass(ResourceNode.class);
        verify(resourceNodeMapper).insert(nodeCaptor.capture());
        assertEquals(USER_ID, nodeCaptor.getValue().getCreatedBy());

        ArgumentCaptor<Space> spaceCaptor = ArgumentCaptor.forClass(Space.class);
        verify(spaceMapper).insert(spaceCaptor.capture());
        assertEquals(SpaceServiceImpl.IDENTITY_NA, spaceCaptor.getValue().getOwnerUserId());
        assertEquals(SpaceServiceImpl.IDENTITY_NA, spaceCaptor.getValue().getDepartmentId());
    }

    private void stubBootstrapInserts() {
        when(spaceMapper.insert(any(Space.class))).thenAnswer((Answer<Integer>) invocation -> {
            Space s = invocation.getArgument(0);
            s.setId(SPACE_ID);
            return 1;
        });
        when(resourceNodeMapper.insert(any(ResourceNode.class))).thenAnswer((Answer<Integer>) invocation -> {
            ResourceNode n = invocation.getArgument(0);
            n.setId(ROOT_ID);
            return 1;
        });
        when(resourceClosureMapper.insert(any(ResourceClosure.class))).thenReturn(1);
        when(resourceRelationMapper.insert(any(ResourceRelation.class))).thenReturn(1);
        when(spaceMapper.updateById(any(Space.class))).thenReturn(1);
    }
}
