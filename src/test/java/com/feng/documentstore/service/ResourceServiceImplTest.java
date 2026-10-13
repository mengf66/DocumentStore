package com.feng.documentstore.service;

import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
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
import com.feng.documentstore.service.impl.ResourceServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
class ResourceServiceImplTest {

    @Mock
    private ResourceNodeMapper resourceNodeMapper;
    @Mock
    private ResourceClosureMapper resourceClosureMapper;
    @Mock
    private ResourceRelationMapper resourceRelationMapper;
    @Mock
    private SpaceMapper spaceMapper;
    @Mock
    private AuthorizationService authorizationService;
    @Mock
    private AuditService auditService;

    @InjectMocks
    private ResourceServiceImpl resourceService;

    private static final Long ORG_ID = 10L;
    private static final Long OTHER_ORG_ID = 11L;
    private static final Long USER_ID = 2L;
    private static final Long TARGET_USER_ID = 7L;
    private static final Long SPACE_ID = 50L;
    private static final Long NODE_ID = 200L;
    private static final Long CHILD_ID = 201L;
    private static final Long GRAND_ID = 202L;
    private static final Long PARENT_ID = 150L;
    private static final Long NEW_ID = 300L;
    private static final Long RELATION_ID = 9001L;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(resourceService, "resourceNodeMapper", resourceNodeMapper);
        ReflectionTestUtils.setField(resourceService, "resourceClosureMapper", resourceClosureMapper);
        ReflectionTestUtils.setField(resourceService, "resourceRelationMapper", resourceRelationMapper);
        ReflectionTestUtils.setField(resourceService, "spaceMapper", spaceMapper);
        ReflectionTestUtils.setField(resourceService, "authorizationService", authorizationService);
        ReflectionTestUtils.setField(resourceService, "auditService", auditService);
    }

    @Test
    void trash_cascadesTrashedStatusUsingClosureDescendants() {
        ResourceNode folder = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_FOLDER, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(folder);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_DELETE)).thenReturn(allow());
        when(resourceClosureMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                closure(NODE_ID, NODE_ID, 0),
                closure(NODE_ID, CHILD_ID, 1),
                closure(NODE_ID, GRAND_ID, 2)));

        resourceService.trash(ORG_ID, USER_ID, NODE_ID);

        ArgumentCaptor<Wrapper> closureCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(resourceClosureMapper).selectList(closureCaptor.capture());
        @SuppressWarnings("rawtypes")
        AbstractWrapper closureQuery = (AbstractWrapper) closureCaptor.getValue();
        assertTrue(closureQuery.getSqlSegment().contains("ancestor_id"));
        assertTrue(paramsContain(closureQuery.getParamNameValuePairs(), NODE_ID));

        @SuppressWarnings("rawtypes")
        ArgumentCaptor<UpdateWrapper> updateCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(resourceNodeMapper).update(isNull(), updateCaptor.capture());
        UpdateWrapper<?> update = updateCaptor.getValue();
        assertNotNull(update.getSqlSet());
        assertTrue(update.getSqlSet().contains("status"));
        assertTrue(update.getSqlSet().contains("deleted_at"));
        assertTrue(update.getSqlSet().contains("trash_cohort"));
        assertTrue(update.getSqlSegment().contains("id"));
        assertTrue(update.getSqlSegment().contains("status"));
        Map<String, Object> params = update.getParamNameValuePairs();
        assertTrue(paramsContain(params, AuthzConstants.STATUS_TRASHED));
        assertTrue(paramsContain(params, AuthzConstants.STATUS_ACTIVE));
        assertTrue(paramsContain(params, NODE_ID));
        assertTrue(paramsContain(params, CHILD_ID));
        assertTrue(paramsContain(params, GRAND_ID));
        assertTrue(containsDate(params));
        assertNotNull(uuidParam(params));
        verify(resourceNodeMapper, never()).updateById(any(ResourceNode.class));
    }

    @Test
    void restore_permissionDenied_doesNotChangeStatus() {
        ResourceNode trashed = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_FOLDER, AuthzConstants.STATUS_TRASHED);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(trashed);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_RESTORE))
                .thenReturn(deny(AuthorizationDecision.REASON_INSUFFICIENT_PERMISSION));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> resourceService.restore(ORG_ID, USER_ID, NODE_ID));

        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        assertEquals(AuthzConstants.STATUS_TRASHED, trashed.getStatus());
        verify(resourceNodeMapper, never()).update(isNull(), any(Wrapper.class));
        verify(resourceNodeMapper, never()).updateById(any(ResourceNode.class));
        verify(resourceClosureMapper, never()).delete(any(Wrapper.class));
    }

    @Test
    void restore_leavesIndependentlyTrashedChild() {
        Date sameSecond = new Date(1_700_000_000_000L);
        ResourceNode folder = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_FOLDER, AuthzConstants.STATUS_TRASHED);
        folder.setDeletedAt(sameSecond);
        folder.setTrashCohort("cohort-parent");
        ResourceNode cascadeChild = node(CHILD_ID, NODE_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_TRASHED);
        cascadeChild.setDeletedAt(new Date(sameSecond.getTime()));
        cascadeChild.setTrashCohort("cohort-parent");
        ResourceNode independent = node(GRAND_ID, NODE_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_TRASHED);
        independent.setDeletedAt(new Date(sameSecond.getTime()));
        independent.setTrashCohort("cohort-independent");
        ResourceNode parent = node(PARENT_ID, null, AuthzConstants.RESOURCE_SPACE_ROOT, AuthzConstants.STATUS_ACTIVE);

        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(folder);
        when(resourceNodeMapper.selectById(PARENT_ID)).thenReturn(parent);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_RESTORE)).thenReturn(allow());
        when(resourceClosureMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                closure(NODE_ID, NODE_ID, 0),
                closure(NODE_ID, CHILD_ID, 1),
                closure(NODE_ID, GRAND_ID, 1)));
        when(resourceNodeMapper.selectBatchIds(any())).thenReturn(Arrays.asList(folder, cascadeChild, independent));
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(space(AuthzConstants.SPACE_CLUB, 0L));

        resourceService.restore(ORG_ID, USER_ID, NODE_ID);

        assertEquals(AuthzConstants.STATUS_TRASHED, independent.getStatus());
        assertEquals("cohort-independent", independent.getTrashCohort());
        assertEquals(sameSecond, independent.getDeletedAt());

        @SuppressWarnings("rawtypes")
        ArgumentCaptor<UpdateWrapper> updateCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(resourceNodeMapper).update(isNull(), updateCaptor.capture());
        UpdateWrapper<?> update = updateCaptor.getValue();
        assertTrue(update.getSqlSet().contains("trash_cohort"));
        assertTrue(update.getSqlSegment().contains("id"));
        Map<String, Object> params = update.getParamNameValuePairs();
        assertTrue(paramsContain(params, NODE_ID));
        assertTrue(paramsContain(params, CHILD_ID));
        assertTrue(paramsContain(params, AuthzConstants.STATUS_ACTIVE));
        assertTrue(!paramsContain(params, GRAND_ID));
        assertTrue(!paramsContain(params, "cohort-independent"));
        assertTrue(!update.getSqlSet().contains("inheritance_mode"));
    }

    @Test
    void restore_unavailableParent_setsRestricted() {
        Long missingParentId = 999L;
        ResourceNode trashed = node(NODE_ID, missingParentId, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.STATUS_TRASHED);
        trashed.setInheritanceMode(AuthzConstants.INHERIT);
        ResourceNode oldParent = node(missingParentId, PARENT_ID, AuthzConstants.RESOURCE_FOLDER,
                AuthzConstants.STATUS_TRASHED);
        ResourceNode root = node(PARENT_ID, null, AuthzConstants.RESOURCE_SPACE_ROOT, AuthzConstants.STATUS_ACTIVE);
        root.setInheritanceMode(AuthzConstants.INHERIT);

        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(trashed);
        when(resourceNodeMapper.selectById(missingParentId)).thenReturn(oldParent);
        when(resourceNodeMapper.selectById(PARENT_ID)).thenReturn(root);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_RESTORE)).thenReturn(allow());
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(space(AuthzConstants.SPACE_DEPARTMENT, 0L));
        when(resourceNodeMapper.selectBatchIds(any())).thenReturn(Collections.singletonList(trashed));

        resourceService.restore(ORG_ID, USER_ID, NODE_ID);

        @SuppressWarnings("rawtypes")
        ArgumentCaptor<UpdateWrapper> updateCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(resourceNodeMapper, times(2)).update(isNull(), updateCaptor.capture());
        boolean sawRestricted = false;
        for (UpdateWrapper<?> update : updateCaptor.getAllValues()) {
            String sqlSet = update.getSqlSet();
            assertNotNull(sqlSet);
            if (sqlSet.contains("parent_id")) {
                assertTrue(sqlSet.contains("inheritance_mode"));
                assertTrue(paramsContain(update.getParamNameValuePairs(), AuthzConstants.RESTRICTED));
                assertTrue(paramsContain(update.getParamNameValuePairs(), PARENT_ID));
                sawRestricted = true;
            } else {
                assertTrue(!sqlSet.contains("inheritance_mode"));
            }
        }
        assertTrue(sawRestricted);
    }

    @Test
    void restore_unavailableParent_personalKeepsInherit() {
        Long missingParentId = 999L;
        ResourceNode trashed = node(NODE_ID, missingParentId, AuthzConstants.RESOURCE_DOCUMENT,
                AuthzConstants.STATUS_TRASHED);
        trashed.setInheritanceMode(AuthzConstants.INHERIT);
        ResourceNode oldParent = node(missingParentId, PARENT_ID, AuthzConstants.RESOURCE_FOLDER,
                AuthzConstants.STATUS_TRASHED);
        ResourceNode root = node(PARENT_ID, null, AuthzConstants.RESOURCE_SPACE_ROOT, AuthzConstants.STATUS_ACTIVE);

        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(trashed);
        when(resourceNodeMapper.selectById(missingParentId)).thenReturn(oldParent);
        when(resourceNodeMapper.selectById(PARENT_ID)).thenReturn(root);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_RESTORE)).thenReturn(allow());
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(space(AuthzConstants.SPACE_PERSONAL, USER_ID));
        when(resourceNodeMapper.selectBatchIds(any())).thenReturn(Collections.singletonList(trashed));

        resourceService.restore(ORG_ID, USER_ID, NODE_ID);

        @SuppressWarnings("rawtypes")
        ArgumentCaptor<UpdateWrapper> updateCaptor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(resourceNodeMapper, times(2)).update(isNull(), updateCaptor.capture());
        boolean sawReparent = false;
        for (UpdateWrapper<?> update : updateCaptor.getAllValues()) {
            String sqlSet = update.getSqlSet();
            assertNotNull(sqlSet);
            if (sqlSet.contains("parent_id")) {
                assertTrue(!sqlSet.contains("inheritance_mode"));
                assertTrue(paramsContain(update.getParamNameValuePairs(), PARENT_ID));
                sawReparent = true;
            }
        }
        assertTrue(sawReparent);
    }

    @Test
    void purge_activeNode_isConflict() {
        ResourceNode live = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(live);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_PURGE)).thenReturn(allow());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> resourceService.purge(ORG_ID, USER_ID, NODE_ID));

        assertEquals(ErrorCode.CONFLICT, ex.getErrorCode());
        assertEquals(AuthzConstants.STATUS_ACTIVE, live.getStatus());
        verify(resourceNodeMapper, never()).update(isNull(), any(Wrapper.class));
        verify(resourceNodeMapper, never()).selectBatchIds(any());
    }

    @Test
    void listChildren_omitsChildCallerCannotRead() {
        ResourceNode parent = node(PARENT_ID, null, AuthzConstants.RESOURCE_FOLDER, AuthzConstants.STATUS_ACTIVE);
        ResourceNode visible = node(CHILD_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        ResourceNode hidden = node(GRAND_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(PARENT_ID)).thenReturn(parent);
        when(authorizationService.check(USER_ID, ORG_ID, PARENT_ID, AuthzConstants.ACTION_READ)).thenReturn(allow());
        when(resourceNodeMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(visible, hidden));
        when(authorizationService.can(USER_ID, ORG_ID, CHILD_ID, AuthzConstants.ACTION_READ)).thenReturn(true);
        when(authorizationService.can(USER_ID, ORG_ID, GRAND_ID, AuthzConstants.ACTION_READ)).thenReturn(false);

        List<ResourceNode> result = resourceService.listChildren(ORG_ID, USER_ID, PARENT_ID);

        assertEquals(1, result.size());
        assertEquals(CHILD_ID, result.get(0).getId());
    }

    @Test
    void create_rejectsDepthAbove32IncludingNewNode() {
        ResourceNode parent = node(PARENT_ID, 1L, AuthzConstants.RESOURCE_FOLDER, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(PARENT_ID)).thenReturn(parent);
        when(authorizationService.check(USER_ID, ORG_ID, PARENT_ID, AuthzConstants.ACTION_CREATE_CHILD))
                .thenReturn(allow());
        when(resourceClosureMapper.selectList(any(Wrapper.class)))
                .thenReturn(Arrays.asList(closure(1L, PARENT_ID, ResourceServiceImpl.MAX_DEPTH)));

        BusinessException ex = assertThrows(BusinessException.class, () -> resourceService.create(
                ORG_ID, USER_ID, "too-deep", AuthzConstants.RESOURCE_FOLDER, PARENT_ID, null));

        assertEquals(ErrorCode.CONFLICT, ex.getErrorCode());
        verify(resourceNodeMapper, never()).insert(any(ResourceNode.class));
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
    }

    @Test
    void create_inClubSpace_writesEditorOnNewNodeAndClosure() {
        ResourceNode parent = node(PARENT_ID, null, AuthzConstants.RESOURCE_SPACE_ROOT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(PARENT_ID)).thenReturn(parent);
        when(authorizationService.check(USER_ID, ORG_ID, PARENT_ID, AuthzConstants.ACTION_CREATE_CHILD))
                .thenReturn(allow());
        when(resourceClosureMapper.selectList(any(Wrapper.class)))
                .thenReturn(Arrays.asList(closure(PARENT_ID, PARENT_ID, 0)));
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(space(AuthzConstants.SPACE_CLUB, 0L));
        when(resourceNodeMapper.insert(any(ResourceNode.class))).thenAnswer((Answer<Integer>) invocation -> {
            ResourceNode inserted = invocation.getArgument(0);
            inserted.setId(NEW_ID);
            return 1;
        });

        Long id = resourceService.create(
                ORG_ID, USER_ID, " notes ", AuthzConstants.RESOURCE_DOCUMENT, PARENT_ID, null);

        assertEquals(NEW_ID, id);
        ArgumentCaptor<ResourceNode> nodeCaptor = ArgumentCaptor.forClass(ResourceNode.class);
        verify(resourceNodeMapper).insert(nodeCaptor.capture());
        ResourceNode saved = nodeCaptor.getValue();
        assertEquals("notes", saved.getName());
        assertEquals(USER_ID, saved.getCreatedBy());
        assertEquals(AuthzConstants.RESOURCE_DOCUMENT, saved.getType());
        assertEquals(AuthzConstants.INHERIT, saved.getInheritanceMode());
        assertEquals(PARENT_ID, saved.getParentId());
        assertEquals(AuthzConstants.STATUS_ACTIVE, saved.getStatus());

        ArgumentCaptor<ResourceClosure> closureCaptor = ArgumentCaptor.forClass(ResourceClosure.class);
        verify(resourceClosureMapper, times(2)).insert(closureCaptor.capture());
        List<ResourceClosure> links = closureCaptor.getAllValues();
        assertEquals(NEW_ID, links.get(0).getAncestorId());
        assertEquals(NEW_ID, links.get(0).getDescendantId());
        assertEquals(Integer.valueOf(0), links.get(0).getDepth());
        assertEquals(PARENT_ID, links.get(1).getAncestorId());
        assertEquals(NEW_ID, links.get(1).getDescendantId());
        assertEquals(Integer.valueOf(1), links.get(1).getDepth());

        ArgumentCaptor<ResourceRelation> relCaptor = ArgumentCaptor.forClass(ResourceRelation.class);
        verify(resourceRelationMapper).insert(relCaptor.capture());
        ResourceRelation rel = relCaptor.getValue();
        assertEquals(ORG_ID, rel.getOrganizationId());
        assertEquals(NEW_ID, rel.getResourceId());
        assertEquals(AuthzConstants.SUBJECT_USER, rel.getSubjectType());
        assertEquals(USER_ID, rel.getSubjectId());
        assertEquals(AuthzConstants.REL_EDITOR, rel.getRelation());
        assertEquals(AuthzConstants.GRANT_SOURCE_DIRECT, rel.getGrantSource());
        assertEquals(AuthzConstants.STATUS_ACTIVE, rel.getStatus());
        verify(resourceRelationMapper, never()).update(any(), any());
        verify(resourceRelationMapper, never()).updateById(any());
    }

    @Test
    void create_personalOwner_doesNotAddSecondRelation() {
        ResourceNode parent = node(PARENT_ID, null, AuthzConstants.RESOURCE_SPACE_ROOT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(PARENT_ID)).thenReturn(parent);
        when(authorizationService.check(USER_ID, ORG_ID, PARENT_ID, AuthzConstants.ACTION_CREATE_CHILD))
                .thenReturn(allow());
        when(resourceClosureMapper.selectList(any(Wrapper.class)))
                .thenReturn(Arrays.asList(closure(PARENT_ID, PARENT_ID, 0)));
        when(spaceMapper.selectById(SPACE_ID)).thenReturn(space(AuthzConstants.SPACE_PERSONAL, USER_ID));
        when(resourceNodeMapper.insert(any(ResourceNode.class))).thenAnswer((Answer<Integer>) invocation -> {
            invocation.<ResourceNode>getArgument(0).setId(NEW_ID);
            return 1;
        });

        resourceService.create(ORG_ID, USER_ID, "mine", AuthzConstants.RESOURCE_FOLDER, PARENT_ID, AuthzConstants.INHERIT);

        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
        verify(resourceClosureMapper, times(2)).insert(any(ResourceClosure.class));
    }

    @Test
    void get_wrongOrganization_isNotFound() {
        ResourceNode node = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        node.setOrganizationId(OTHER_ORG_ID);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(node);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> resourceService.get(ORG_ID, USER_ID, NODE_ID));

        assertEquals(ErrorCode.NOT_FOUND, ex.getErrorCode());
        verify(authorizationService, never()).check(any(), any(), any(), any());
    }

    @Test
    void share_insertsUserViewerActive() {
        ResourceNode node = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(node);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE)).thenReturn(allow());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        resourceService.share(ORG_ID, USER_ID, NODE_ID, TARGET_USER_ID, AuthzConstants.REL_VIEWER);

        verify(authorizationService).check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE);
        ArgumentCaptor<ResourceRelation> relCaptor = ArgumentCaptor.forClass(ResourceRelation.class);
        verify(resourceRelationMapper).insert(relCaptor.capture());
        ResourceRelation rel = relCaptor.getValue();
        assertEquals(ORG_ID, rel.getOrganizationId());
        assertEquals(NODE_ID, rel.getResourceId());
        assertEquals(AuthzConstants.SUBJECT_USER, rel.getSubjectType());
        assertEquals(TARGET_USER_ID, rel.getSubjectId());
        assertEquals(AuthzConstants.REL_VIEWER, rel.getRelation());
        assertEquals(USER_ID, rel.getGrantedBy());
        assertEquals(AuthzConstants.GRANT_SOURCE_DIRECT, rel.getGrantSource());
        assertEquals(AuthzConstants.STATUS_ACTIVE, rel.getStatus());
        assertNotNull(rel.getCreatedAt());
        verify(resourceRelationMapper, never()).update(any(), any());
        verify(resourceRelationMapper, never()).updateById(any());
    }

    @Test
    void share_upsertsExistingRelationToActiveViewer() {
        ResourceNode node = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(node);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE)).thenReturn(allow());
        ResourceRelation existing = userRelation(RELATION_ID, TARGET_USER_ID, AuthzConstants.REL_EDITOR,
                AuthzConstants.STATUS_REVOKED);
        existing.setRevokedAt(new Date());
        existing.setExpiresAt(new Date());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(existing));

        resourceService.share(ORG_ID, USER_ID, NODE_ID, TARGET_USER_ID, AuthzConstants.REL_VIEWER);

        verify(authorizationService).check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE);
        ArgumentCaptor<Wrapper> updateCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(resourceRelationMapper).update(isNull(), updateCaptor.capture());
        @SuppressWarnings("rawtypes")
        UpdateWrapper update = (UpdateWrapper) updateCaptor.getValue();
        String sqlSet = update.getSqlSet();
        assertTrue(sqlSet.contains("expires_at"));
        assertTrue(sqlSet.contains("revoked_at"));
        Map<String, Object> params = update.getParamNameValuePairs();
        assertTrue(paramsContain(params, AuthzConstants.REL_VIEWER));
        assertTrue(paramsContain(params, AuthzConstants.STATUS_ACTIVE));
        assertTrue(paramsContain(params, AuthzConstants.GRANT_SOURCE_DIRECT));
        assertTrue(paramsContain(params, USER_ID));
        assertTrue(paramsContain(params, null));
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
    }

    @Test
    void share_invalidRelation_isNullError() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> resourceService.share(ORG_ID, USER_ID, NODE_ID, TARGET_USER_ID, "ADMIN"));

        assertEquals(ErrorCode.NULL_ERROR, ex.getErrorCode());
        verify(resourceNodeMapper, never()).selectById(any());
        verify(authorizationService, never()).check(any(), any(), any(), any());
    }

    @Test
    void revokeShare_setsRevokedStatus() {
        ResourceNode node = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(node);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE)).thenReturn(allow());
        ResourceRelation existing = userRelation(RELATION_ID, TARGET_USER_ID, AuthzConstants.REL_VIEWER,
                AuthzConstants.STATUS_ACTIVE);
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(existing));

        resourceService.revokeShare(ORG_ID, USER_ID, NODE_ID, TARGET_USER_ID);

        verify(authorizationService).check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE);
        ArgumentCaptor<Wrapper> updateCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(resourceRelationMapper).update(isNull(), updateCaptor.capture());
        @SuppressWarnings("rawtypes")
        AbstractWrapper update = (AbstractWrapper) updateCaptor.getValue();
        Map<String, Object> params = update.getParamNameValuePairs();
        assertTrue(paramsContain(params, AuthzConstants.STATUS_REVOKED));
        assertTrue(paramsContainDate(params));
    }

    @Test
    void listAcl_returnsActiveUserRelationsOnly() {
        ResourceNode node = node(NODE_ID, PARENT_ID, AuthzConstants.RESOURCE_DOCUMENT, AuthzConstants.STATUS_ACTIVE);
        when(resourceNodeMapper.selectById(NODE_ID)).thenReturn(node);
        when(authorizationService.check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE)).thenReturn(allow());
        ResourceRelation active = userRelation(RELATION_ID, TARGET_USER_ID, AuthzConstants.REL_VIEWER,
                AuthzConstants.STATUS_ACTIVE);
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(active));

        List<ResourceRelation> rows = resourceService.listAcl(ORG_ID, USER_ID, NODE_ID);

        verify(authorizationService).check(USER_ID, ORG_ID, NODE_ID, AuthzConstants.ACTION_SHARE);
        assertEquals(1, rows.size());
        assertEquals(TARGET_USER_ID, rows.get(0).getSubjectId());
        ArgumentCaptor<Wrapper> queryCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(resourceRelationMapper).selectList(queryCaptor.capture());
        @SuppressWarnings("rawtypes")
        AbstractWrapper query = (AbstractWrapper) queryCaptor.getValue();
        assertTrue(query.getSqlSegment().contains("subject_type"));
        assertTrue(paramsContain(query.getParamNameValuePairs(), AuthzConstants.SUBJECT_USER));
        assertTrue(paramsContain(query.getParamNameValuePairs(), AuthzConstants.STATUS_ACTIVE));
        assertTrue(paramsContain(query.getParamNameValuePairs(), NODE_ID));
    }

    private static AuthorizationDecision allow() {
        AuthorizationDecision decision = new AuthorizationDecision();
        decision.setAllowed(true);
        decision.setReasonCode(AuthorizationDecision.REASON_ALLOWED_BY_DIRECT_RELATION);
        return decision;
    }

    private static AuthorizationDecision deny(String reason) {
        AuthorizationDecision decision = new AuthorizationDecision();
        decision.setAllowed(false);
        decision.setReasonCode(reason);
        return decision;
    }

    private static ResourceNode node(Long id, Long parentId, String type, String status) {
        ResourceNode node = new ResourceNode();
        node.setId(id);
        node.setOrganizationId(ORG_ID);
        node.setSpaceId(SPACE_ID);
        node.setParentId(parentId);
        node.setType(type);
        node.setName("n-" + id);
        node.setStatus(status);
        node.setCreatedBy(USER_ID);
        return node;
    }

    private static Space space(String type, Long ownerUserId) {
        Space space = new Space();
        space.setId(SPACE_ID);
        space.setOrganizationId(ORG_ID);
        space.setType(type);
        space.setOwnerUserId(ownerUserId);
        space.setDepartmentId(0L);
        space.setRootResourceId(PARENT_ID);
        space.setStatus(AuthzConstants.STATUS_ACTIVE);
        return space;
    }

    private static ResourceClosure closure(Long ancestorId, Long descendantId, int depth) {
        ResourceClosure closure = new ResourceClosure();
        closure.setAncestorId(ancestorId);
        closure.setDescendantId(descendantId);
        closure.setDepth(depth);
        return closure;
    }

    private static ResourceRelation userRelation(Long id, Long subjectId, String relation, String status) {
        ResourceRelation rel = new ResourceRelation();
        rel.setId(id);
        rel.setOrganizationId(ORG_ID);
        rel.setResourceId(NODE_ID);
        rel.setSubjectType(AuthzConstants.SUBJECT_USER);
        rel.setSubjectId(subjectId);
        rel.setRelation(relation);
        rel.setStatus(status);
        rel.setGrantSource(AuthzConstants.GRANT_SOURCE_DIRECT);
        return rel;
    }

    private static boolean paramsContainDate(Map<String, Object> params) {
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

    private static String uuidParam(Map<String, Object> params) {
        if (params == null) {
            return null;
        }
        for (Object value : params.values()) {
            if (value instanceof String && ((String) value).matches(
                    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
                return (String) value;
            }
        }
        return null;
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
