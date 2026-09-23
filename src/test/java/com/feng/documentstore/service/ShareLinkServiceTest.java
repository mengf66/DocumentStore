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
import com.feng.documentstore.mapper.ShareLinkMapper;
import com.feng.documentstore.mapper.SpaceMapper;
import com.feng.documentstore.mapper.UserMapper;
import com.feng.documentstore.model.domain.ResourceNode;
import com.feng.documentstore.model.domain.ResourceRelation;
import com.feng.documentstore.model.domain.ShareLink;
import com.feng.documentstore.model.domain.Space;
import com.feng.documentstore.model.domain.User;
import com.feng.documentstore.model.response.AuthorizationDecision;
import com.feng.documentstore.model.response.PublicResourceView;
import com.feng.documentstore.model.response.ShareClaimResult;
import com.feng.documentstore.model.response.ShareLinkCreated;
import com.feng.documentstore.service.impl.AuthorizationServiceImpl;
import com.feng.documentstore.service.impl.ShareLinkServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShareLinkServiceTest {

    @Mock
    private ShareLinkMapper shareLinkMapper;
    @Mock
    private ResourceNodeMapper resourceNodeMapper;
    @Mock
    private ResourceRelationMapper resourceRelationMapper;
    @Mock
    private AuthorizationService authorizationService;
    @Mock
    private AuditService auditService;

    @InjectMocks
    private ShareLinkServiceImpl shareLinkService;

    private static final Long ORG_ID = 10L;
    private static final Long USER_ID = 2L;
    private static final Long CLAIMER_ID = 8L;
    private static final Long SPACE_ID = 50L;
    private static final Long RESOURCE_ID = 200L;
    private static final Long LINK_ID = 70L;
    private static final String RAW_TOKEN = "abc123publictoken";

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(shareLinkService, "shareLinkMapper", shareLinkMapper);
        ReflectionTestUtils.setField(shareLinkService, "resourceNodeMapper", resourceNodeMapper);
        ReflectionTestUtils.setField(shareLinkService, "resourceRelationMapper", resourceRelationMapper);
        ReflectionTestUtils.setField(shareLinkService, "authorizationService", authorizationService);
        ReflectionTestUtils.setField(shareLinkService, "auditService", auditService);
    }

    @Test
    void create_publicView_storesSha256HexAndReturnsRawTokenOnce() {
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(authorizationService.check(USER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_SHARE))
                .thenReturn(allow());
        when(shareLinkMapper.insert(any(ShareLink.class))).thenAnswer(invocation -> {
            invocation.<ShareLink>getArgument(0).setId(LINK_ID);
            return 1;
        });

        ShareLinkCreated created = shareLinkService.create(
                ORG_ID, USER_ID, RESOURCE_ID, AuthzConstants.LINK_PUBLIC_VIEW, null, null);

        assertEquals(LINK_ID, created.getId());
        assertNotNull(created.getToken());
        assertTrue(created.getToken().length() >= 32);
        ArgumentCaptor<ShareLink> captor = ArgumentCaptor.forClass(ShareLink.class);
        verify(shareLinkMapper).insert(captor.capture());
        ShareLink saved = captor.getValue();
        assertEquals(AuthzConstants.LINK_PUBLIC_VIEW, saved.getLinkType());
        assertEquals("PUBLIC_VIEW", saved.getLinkType());
        assertEquals(AuthzConstants.REL_VIEWER, saved.getRelation());
        assertEquals(AuthzConstants.STATUS_ACTIVE, saved.getStatus());
        assertEquals(Integer.valueOf(0), saved.getClaimedCount());
        assertEquals(ORG_ID, saved.getOrganizationId());
        assertEquals(RESOURCE_ID, saved.getResourceId());
        assertEquals(USER_ID, saved.getCreatedBy());
        assertNull(saved.getExpiresAt());
        String hash = saved.getTokenHash();
        assertEquals(ShareLinkServiceImpl.sha256Hex(created.getToken()), hash);
        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertNotEquals(created.getToken(), hash);
        assertFalse(hash.contains(created.getToken()));
    }

    @Test
    void create_claimEdit_storesEditorNotUsedForPublic() {
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(authorizationService.check(USER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_SHARE))
                .thenReturn(allow());
        when(shareLinkMapper.insert(any(ShareLink.class))).thenReturn(1);

        shareLinkService.create(ORG_ID, USER_ID, RESOURCE_ID, "CLAIM_EDIT", null, 3);

        ArgumentCaptor<ShareLink> captor = ArgumentCaptor.forClass(ShareLink.class);
        verify(shareLinkMapper).insert(captor.capture());
        assertEquals(AuthzConstants.LINK_CLAIM_EDIT, captor.getValue().getLinkType());
        assertEquals(AuthzConstants.REL_EDITOR, captor.getValue().getRelation());
        assertEquals(Integer.valueOf(3), captor.getValue().getMaxClaims());
    }

    @Test
    void create_withoutShare_isForbidden() {
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(authorizationService.check(USER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_SHARE))
                .thenReturn(deny(AuthorizationDecision.REASON_INSUFFICIENT_PERMISSION));

        BusinessException ex = assertThrows(BusinessException.class, () -> shareLinkService.create(
                ORG_ID, USER_ID, RESOURCE_ID, AuthzConstants.LINK_PUBLIC_VIEW, null, null));

        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(shareLinkMapper, never()).insert(any(ShareLink.class));
    }

    @Test
    void create_invalidLinkType_isNullError() {
        BusinessException ex = assertThrows(BusinessException.class, () -> shareLinkService.create(
                ORG_ID, USER_ID, RESOURCE_ID, "PUBLIC_EDIT", null, null));

        assertEquals(ErrorCode.NULL_ERROR, ex.getErrorCode());
        verify(resourceNodeMapper, never()).selectById(any());
        verify(authorizationService, never()).check(any(), any(), any(), any());
    }

    @Test
    void readPublic_expired_isGone() {
        ShareLink link = publicLink();
        link.setExpiresAt(new Date(System.currentTimeMillis() - 60_000L));
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.readPublic(RAW_TOKEN, AuthzConstants.ACTION_READ));

        assertEquals(ErrorCode.GONE, ex.getErrorCode());
        verify(resourceNodeMapper, never()).selectById(any());
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
    }

    @Test
    void readPublic_success_returnsReadDto() {
        when(shareLinkMapper.selectList(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(publicLink()));
        ResourceNode node = activeNode();
        node.setName("notes");
        node.setType(AuthzConstants.RESOURCE_DOCUMENT);
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(node);

        PublicResourceView view = shareLinkService.readPublic(RAW_TOKEN, AuthzConstants.ACTION_READ);

        assertEquals(RESOURCE_ID, view.getId());
        assertEquals("notes", view.getName());
        assertEquals(AuthzConstants.RESOURCE_DOCUMENT, view.getType());
        assertEquals(PublicResourceView.CONTENT_PLACEHOLDER, view.getContentPlaceholder());
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
        verify(shareLinkMapper, never()).update(any(), any());

        ArgumentCaptor<Wrapper> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(shareLinkMapper).selectList(query.capture());
        @SuppressWarnings("rawtypes")
        AbstractWrapper wrapper = (AbstractWrapper) query.getValue();
        assertTrue(wrapper.getSqlSegment().contains("token_hash"));
        assertTrue(paramsContain(wrapper.getParamNameValuePairs(), ShareLinkServiceImpl.sha256Hex(RAW_TOKEN)));
        assertFalse(paramsContain(wrapper.getParamNameValuePairs(), RAW_TOKEN));
    }

    @Test
    void readPublic_revoked_isGone() {
        ShareLink link = publicLink();
        link.setStatus(AuthzConstants.STATUS_REVOKED);
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.readPublic(RAW_TOKEN, AuthzConstants.ACTION_READ));

        assertEquals(ErrorCode.GONE, ex.getErrorCode());
    }

    @Test
    void readPublic_exhausted_isGone() {
        ShareLink link = publicLink();
        link.setMaxClaims(Integer.valueOf(1));
        link.setClaimedCount(Integer.valueOf(1));
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.readPublic(RAW_TOKEN, AuthzConstants.ACTION_READ));

        assertEquals(ErrorCode.GONE, ex.getErrorCode());
    }

    @Test
    void readPublic_maxClaims_incrementsUseCount() {
        ShareLink link = publicLink();
        link.setMaxClaims(Integer.valueOf(2));
        link.setClaimedCount(Integer.valueOf(1));
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(shareLinkMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);
        ShareLink fresh = publicLink();
        fresh.setMaxClaims(Integer.valueOf(2));
        fresh.setClaimedCount(Integer.valueOf(2));
        when(shareLinkMapper.selectById(LINK_ID)).thenReturn(fresh);

        PublicResourceView view = shareLinkService.readPublic(RAW_TOKEN, AuthzConstants.ACTION_READ);

        assertEquals(RESOURCE_ID, view.getId());
        assertIncrementedTo(2);
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
    }

    @Test
    void readPublic_recheckAfterIncrement_overCap_isGone() {
        ShareLink link = publicLink();
        link.setMaxClaims(Integer.valueOf(1));
        link.setClaimedCount(Integer.valueOf(0));
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(shareLinkMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);
        ShareLink fresh = publicLink();
        fresh.setMaxClaims(Integer.valueOf(1));
        fresh.setClaimedCount(Integer.valueOf(2));
        when(shareLinkMapper.selectById(LINK_ID)).thenReturn(fresh);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.readPublic(RAW_TOKEN, AuthzConstants.ACTION_READ));

        assertEquals(ErrorCode.GONE, ex.getErrorCode());
    }

    @Test
    void readPublic_edit_isForbidden() {
        ShareLink link = publicLink();
        link.setMaxClaims(Integer.valueOf(1));
        link.setClaimedCount(Integer.valueOf(0));
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.readPublic(RAW_TOKEN, AuthzConstants.ACTION_EDIT));

        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
        verify(resourceNodeMapper, never()).selectById(any());
        verify(shareLinkMapper, never()).update(any(), any());
    }

    @Test
    void claim_activeOwner_claimEdit_doesNotDowngradeOrIncrement() {
        ShareLink link = claimLink(AuthzConstants.LINK_CLAIM_EDIT, AuthzConstants.REL_EDITOR);
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                userRelation(AuthzConstants.REL_OWNER, AuthzConstants.STATUS_ACTIVE)));

        ShareClaimResult result = shareLinkService.claim(CLAIMER_ID, RAW_TOKEN);

        assertEquals(AuthzConstants.REL_OWNER, result.getRelation());
        assertEquals(RESOURCE_ID, result.getResourceId());
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
        verify(resourceRelationMapper, never()).update(any(), any());
        verify(shareLinkMapper, never()).update(any(), any());
    }

    @Test
    void claim_activeEditor_claimView_doesNotDowngradeOrIncrement() {
        ShareLink link = claimLink(AuthzConstants.LINK_CLAIM_VIEW, AuthzConstants.REL_VIEWER);
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                userRelation(AuthzConstants.REL_EDITOR, AuthzConstants.STATUS_ACTIVE)));

        ShareClaimResult result = shareLinkService.claim(CLAIMER_ID, RAW_TOKEN);

        assertEquals(AuthzConstants.REL_EDITOR, result.getRelation());
        verify(resourceRelationMapper, never()).update(any(), any());
        verify(shareLinkMapper, never()).update(any(), any());
    }

    @Test
    void claim_activeViewer_repeatClaimView_doesNotIncrement() {
        ShareLink link = claimLink(AuthzConstants.LINK_CLAIM_VIEW, AuthzConstants.REL_VIEWER);
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                userRelation(AuthzConstants.REL_VIEWER, AuthzConstants.STATUS_ACTIVE)));

        ShareClaimResult result = shareLinkService.claim(CLAIMER_ID, RAW_TOKEN);

        assertEquals(AuthzConstants.REL_VIEWER, result.getRelation());
        verify(resourceRelationMapper, never()).update(any(), any());
        verify(shareLinkMapper, never()).update(any(), any());
    }

    @Test
    void claim_activeViewer_claimEdit_upgradesAndCounts() {
        ShareLink link = claimLink(AuthzConstants.LINK_CLAIM_EDIT, AuthzConstants.REL_EDITOR);
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(
                userRelation(AuthzConstants.REL_VIEWER, AuthzConstants.STATUS_ACTIVE)));
        when(shareLinkMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);
        when(shareLinkMapper.selectById(LINK_ID)).thenReturn(link);

        ShareClaimResult result = shareLinkService.claim(CLAIMER_ID, RAW_TOKEN);

        assertEquals(AuthzConstants.REL_EDITOR, result.getRelation());
        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(resourceRelationMapper).update(isNull(), captor.capture());
        @SuppressWarnings("rawtypes")
        UpdateWrapper relationUpdate = (UpdateWrapper) captor.getValue();
        assertTrue(paramsContain(relationUpdate.getParamNameValuePairs(), AuthzConstants.REL_EDITOR));
        assertFalse(paramsContain(relationUpdate.getParamNameValuePairs(), AuthzConstants.REL_VIEWER));
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
        assertIncrementedTo(1);
    }

    @Test
    void claimView_writesUserViewer_nonMemberCanReadWithoutOrgMembership() {
        ShareLink link = claimLink(AuthzConstants.LINK_CLAIM_VIEW, AuthzConstants.REL_VIEWER);
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(shareLinkMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);
        when(shareLinkMapper.selectById(LINK_ID)).thenReturn(link);

        ShareClaimResult result = shareLinkService.claim(CLAIMER_ID, RAW_TOKEN);

        assertEquals(ORG_ID, result.getOrganizationId());
        assertEquals(RESOURCE_ID, result.getResourceId());
        assertEquals(AuthzConstants.REL_VIEWER, result.getRelation());
        ArgumentCaptor<ResourceRelation> relCaptor = ArgumentCaptor.forClass(ResourceRelation.class);
        verify(resourceRelationMapper).insert(relCaptor.capture());
        ResourceRelation written = relCaptor.getValue();
        assertEquals(AuthzConstants.SUBJECT_USER, written.getSubjectType());
        assertEquals(CLAIMER_ID, written.getSubjectId());
        assertEquals(AuthzConstants.REL_VIEWER, written.getRelation());
        assertEquals(AuthzConstants.STATUS_ACTIVE, written.getStatus());
        assertEquals(AuthzConstants.GRANT_SOURCE_INVITATION, written.getGrantSource());
        assertEquals(ORG_ID, written.getOrganizationId());
        assertIncrementedTo(1);
        assertNonMemberCan(written, true, false);
    }

    @Test
    void claimEdit_writesUserEditor_nonMemberCanRead() {
        ShareLink link = claimLink(AuthzConstants.LINK_CLAIM_EDIT, AuthzConstants.REL_EDITOR);
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(resourceRelationMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(shareLinkMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);
        when(shareLinkMapper.selectById(LINK_ID)).thenReturn(link);

        ShareClaimResult result = shareLinkService.claim(CLAIMER_ID, RAW_TOKEN);

        assertEquals(AuthzConstants.REL_EDITOR, result.getRelation());
        ArgumentCaptor<ResourceRelation> relCaptor = ArgumentCaptor.forClass(ResourceRelation.class);
        verify(resourceRelationMapper).insert(relCaptor.capture());
        ResourceRelation written = relCaptor.getValue();
        assertEquals(AuthzConstants.SUBJECT_USER, written.getSubjectType());
        assertEquals(AuthzConstants.REL_EDITOR, written.getRelation());
        assertNonMemberCan(written, true, true);
    }

    @Test
    void claim_exhausted_isGone() {
        ShareLink link = claimLink(AuthzConstants.LINK_CLAIM_VIEW, AuthzConstants.REL_VIEWER);
        link.setMaxClaims(Integer.valueOf(1));
        link.setClaimedCount(Integer.valueOf(1));
        when(shareLinkMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(link));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.claim(CLAIMER_ID, RAW_TOKEN));

        assertEquals(ErrorCode.GONE, ex.getErrorCode());
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
        verify(shareLinkMapper, never()).update(any(), any());
    }

    @Test
    void claim_publicToken_isForbidden() {
        when(shareLinkMapper.selectList(any(Wrapper.class)))
                .thenReturn(Collections.singletonList(publicLink()));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.claim(CLAIMER_ID, RAW_TOKEN));

        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(resourceRelationMapper, never()).insert(any(ResourceRelation.class));
    }

    @Test
    void claim_nullUser_isUnauthorized() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> shareLinkService.claim(null, RAW_TOKEN));

        assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
        verify(shareLinkMapper, never()).selectList(any());
    }

    @Test
    void revoke_setsStatusRevoked() {
        when(resourceNodeMapper.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(authorizationService.check(USER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_SHARE))
                .thenReturn(allow());
        ShareLink link = publicLink();
        link.setId(LINK_ID);
        when(shareLinkMapper.selectById(LINK_ID)).thenReturn(link);

        shareLinkService.revoke(ORG_ID, USER_ID, RESOURCE_ID, LINK_ID);

        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(shareLinkMapper).update(isNull(), captor.capture());
        @SuppressWarnings("rawtypes")
        UpdateWrapper update = (UpdateWrapper) captor.getValue();
        assertTrue(update.getSqlSet().contains("status"));
        assertTrue(paramsContain(update.getParamNameValuePairs(), AuthzConstants.STATUS_REVOKED));
    }

    private void assertIncrementedTo(int next) {
        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(shareLinkMapper).update(isNull(), captor.capture());
        @SuppressWarnings("rawtypes")
        UpdateWrapper update = (UpdateWrapper) captor.getValue();
        assertTrue(update.getSqlSet().contains("claimed_count"));
        assertTrue(paramsContain(update.getParamNameValuePairs(), Integer.valueOf(next)));
    }

    /**
     * The relation claim just wrote is enough for AuthorizationService even when the user is not a member.
     */
    private void assertNonMemberCan(ResourceRelation written, boolean read, boolean edit) {
        AuthorizationServiceImpl authz = new AuthorizationServiceImpl();
        UserMapper users = mock(UserMapper.class);
        ResourceNodeMapper nodes = mock(ResourceNodeMapper.class);
        ResourceClosureMapper closures = mock(ResourceClosureMapper.class);
        ResourceRelationMapper relations = mock(ResourceRelationMapper.class);
        SpaceMapper spaces = mock(SpaceMapper.class);
        OrganizationService orgs = mock(OrganizationService.class);
        AuditService audit = mock(AuditService.class);
        ReflectionTestUtils.setField(authz, "userMapper", users);
        ReflectionTestUtils.setField(authz, "resourceNodeMapper", nodes);
        ReflectionTestUtils.setField(authz, "resourceClosureMapper", closures);
        ReflectionTestUtils.setField(authz, "resourceRelationMapper", relations);
        ReflectionTestUtils.setField(authz, "spaceMapper", spaces);
        ReflectionTestUtils.setField(authz, "organizationService", orgs);
        ReflectionTestUtils.setField(authz, "auditService", audit);

        User user = new User();
        user.setId(CLAIMER_ID);
        user.setStatus(AuthzConstants.STATUS_ACTIVE);
        when(users.selectById(CLAIMER_ID)).thenReturn(user);
        when(nodes.selectById(RESOURCE_ID)).thenReturn(activeNode());
        when(spaces.selectById(SPACE_ID)).thenReturn(personalSpaceOwnedByOther());
        when(orgs.isActiveOrgMember(ORG_ID, CLAIMER_ID)).thenReturn(false);
        when(relations.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(written));

        assertEquals(read, authz.can(CLAIMER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_READ));
        assertEquals(edit, authz.can(CLAIMER_ID, ORG_ID, RESOURCE_ID, AuthzConstants.ACTION_EDIT));
        verify(orgs, never()).listActiveDepartmentIds(any(), any());
    }

    private ResourceRelation userRelation(String relation, String status) {
        ResourceRelation row = new ResourceRelation();
        row.setId(9006L);
        row.setOrganizationId(ORG_ID);
        row.setResourceId(RESOURCE_ID);
        row.setSubjectType(AuthzConstants.SUBJECT_USER);
        row.setSubjectId(CLAIMER_ID);
        row.setRelation(relation);
        row.setStatus(status);
        return row;
    }

    private ShareLink publicLink() {
        ShareLink link = baseLink();
        link.setLinkType(AuthzConstants.LINK_PUBLIC_VIEW);
        link.setRelation(AuthzConstants.REL_VIEWER);
        return link;
    }

    private ShareLink claimLink(String type, String relation) {
        ShareLink link = baseLink();
        link.setLinkType(type);
        link.setRelation(relation);
        return link;
    }

    private ShareLink baseLink() {
        ShareLink link = new ShareLink();
        link.setId(LINK_ID);
        link.setOrganizationId(ORG_ID);
        link.setResourceId(RESOURCE_ID);
        link.setTokenHash(ShareLinkServiceImpl.sha256Hex(RAW_TOKEN));
        link.setStatus(AuthzConstants.STATUS_ACTIVE);
        link.setClaimedCount(Integer.valueOf(0));
        link.setCreatedBy(USER_ID);
        link.setExpiresAt(null);
        link.setMaxClaims(null);
        return link;
    }

    private ResourceNode activeNode() {
        ResourceNode node = new ResourceNode();
        node.setId(RESOURCE_ID);
        node.setOrganizationId(ORG_ID);
        node.setSpaceId(SPACE_ID);
        node.setType(AuthzConstants.RESOURCE_DOCUMENT);
        node.setName("doc");
        node.setStatus(AuthzConstants.STATUS_ACTIVE);
        node.setInheritanceMode(AuthzConstants.RESTRICTED);
        return node;
    }

    private Space personalSpaceOwnedByOther() {
        Space space = new Space();
        space.setId(SPACE_ID);
        space.setOrganizationId(ORG_ID);
        space.setType(AuthzConstants.SPACE_PERSONAL);
        space.setOwnerUserId(USER_ID);
        space.setDepartmentId(0L);
        return space;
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

    private static boolean paramsContain(Map<String, Object> params, Object expected) {
        if (params == null) {
            return false;
        }
        for (Object value : params.values()) {
            if (expected == null ? value == null : expected.equals(value)) {
                return true;
            }
        }
        return false;
    }
}
