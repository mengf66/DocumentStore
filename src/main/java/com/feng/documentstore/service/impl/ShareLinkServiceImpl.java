package com.feng.documentstore.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.mapper.ResourceNodeMapper;
import com.feng.documentstore.mapper.ResourceRelationMapper;
import com.feng.documentstore.mapper.ShareLinkMapper;
import com.feng.documentstore.model.domain.ResourceNode;
import com.feng.documentstore.model.domain.ResourceRelation;
import com.feng.documentstore.model.domain.ShareLink;
import com.feng.documentstore.model.response.AuthorizationDecision;
import com.feng.documentstore.model.response.PublicResourceView;
import com.feng.documentstore.model.response.ShareClaimResult;
import com.feng.documentstore.model.response.ShareLinkCreated;
import com.feng.documentstore.service.AuditService;
import com.feng.documentstore.service.AuthorizationService;
import com.feng.documentstore.service.ShareLinkService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * L1 is read-only and does not write a relation. L2 writes a USER relation only — no org membership.
 * claimed_count is an L2 claim count, and an L1 use count when max_claims is set.
 * Raw tokens are returned once; the row stores SHA-256 hex.
 */
@Service
public class ShareLinkServiceImpl implements ShareLinkService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    @Autowired
    private ShareLinkMapper shareLinkMapper;

    @Autowired
    private ResourceNodeMapper resourceNodeMapper;

    @Autowired
    private ResourceRelationMapper resourceRelationMapper;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private AuditService auditService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ShareLinkCreated create(Long organizationId, Long actorUserId, Long resourceId,
                                   String linkType, Date expiresAt, Integer maxClaims) {
        requireActor(organizationId, actorUserId);
        String type = normalizeType(linkType);
        if (maxClaims != null && maxClaims.intValue() <= 0) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        Date now = new Date();
        if (expiresAt != null && !expiresAt.after(now)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireShare(actorUserId, organizationId, resourceId);

        String rawToken = newRawToken();
        ShareLink row = new ShareLink();
        row.setOrganizationId(organizationId);
        row.setResourceId(resourceId);
        row.setLinkType(type);
        row.setTokenHash(sha256Hex(rawToken));
        row.setRelation(relationForType(type));
        row.setExpiresAt(expiresAt);
        row.setMaxClaims(maxClaims);
        row.setClaimedCount(Integer.valueOf(0));
        row.setStatus(AuthzConstants.STATUS_ACTIVE);
        row.setCreatedBy(actorUserId);
        row.setCreatedAt(now);
        shareLinkMapper.insert(row);

        auditService.record(organizationId, actorUserId, AuthzConstants.AUDIT_SHARE_LINK_CREATE,
                resourceId, AuthzConstants.RESULT_SUCCESS, null);

        ShareLinkCreated created = new ShareLinkCreated();
        created.setId(row.getId());
        created.setToken(rawToken);
        return created;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long organizationId, Long actorUserId, Long resourceId, Long linkId) {
        requireActor(organizationId, actorUserId);
        if (linkId == null || linkId.longValue() <= 0L) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ResourceNode node = requireNodeInOrg(organizationId, resourceId);
        rejectIfPurged(node);
        requireShare(actorUserId, organizationId, resourceId);
        ShareLink link = shareLinkMapper.selectById(linkId);
        if (link == null
                || !organizationId.equals(link.getOrganizationId())
                || !resourceId.equals(link.getResourceId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        if (AuthzConstants.STATUS_REVOKED.equals(link.getStatus())) {
            return;
        }
        UpdateWrapper<ShareLink> uw = new UpdateWrapper<ShareLink>();
        uw.eq("id", link.getId()).set("status", AuthzConstants.STATUS_REVOKED);
        shareLinkMapper.update(null, uw);
        auditService.record(organizationId, actorUserId, AuthzConstants.AUDIT_SHARE_LINK_REVOKE,
                resourceId, AuthzConstants.RESULT_SUCCESS, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PublicResourceView readPublic(String rawToken, String action) {
        ShareLink link = requireUsable(findByRawToken(rawToken));
        if (!AuthzConstants.LINK_PUBLIC_VIEW.equals(link.getLinkType())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        // PUBLIC_VIEW is read-only. EDIT must not succeed even when the token is valid.
        if (!AuthzConstants.ACTION_READ.equals(action)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        ResourceNode node = requireActiveResource(link);
        // Null max_claims is unlimited and is not counted. A set cap counts successful reads.
        if (link.getMaxClaims() != null) {
            incrementClaims(link);
        }
        PublicResourceView view = new PublicResourceView();
        view.setId(node.getId());
        view.setName(node.getName());
        view.setType(node.getType());
        view.setContentPlaceholder(PublicResourceView.CONTENT_PLACEHOLDER);
        // actor null: L1 has no login. Never audit the raw token.
        auditService.record(link.getOrganizationId(), null, AuthzConstants.AUDIT_SHARE_LINK_PUBLIC_READ,
                node.getId(), AuthzConstants.RESULT_SUCCESS, null);
        return view;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ShareClaimResult claim(Long userId, String rawToken) {
        if (userId == null || userId.longValue() <= 0L) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        ShareLink link = requireUsable(findByRawToken(rawToken));
        String relation = claimRelation(link.getLinkType());
        ResourceNode node = requireActiveResource(link);
        ResourceRelation existing = findUserRelation(link.getResourceId(), userId);
        ShareClaimResult result = new ShareClaimResult();
        result.setOrganizationId(node.getOrganizationId());
        result.setResourceId(node.getId());
        // VIEWER < EDITOR < OWNER. Equal or higher ACTIVE grants are already claimed.
        if (isActiveAtLeast(existing, relation)) {
            result.setRelation(existing.getRelation());
            auditService.record(node.getOrganizationId(), userId, AuthzConstants.AUDIT_SHARE_LINK_CLAIM,
                    node.getId(), AuthzConstants.RESULT_SUCCESS, null);
            return result;
        }
        writeUserRelation(link, userId, relation, existing);
        incrementClaims(link);
        result.setRelation(relation);
        auditService.record(node.getOrganizationId(), userId, AuthzConstants.AUDIT_SHARE_LINK_CLAIM,
                node.getId(), AuthzConstants.RESULT_SUCCESS, null);
        return result;
    }

    /**
     * UUID plus 16 random bytes, hex-only so the value is safe in a path segment.
     */
    private static String newRawToken() {
        byte[] extra = new byte[16];
        RANDOM.nextBytes(extra);
        return UUID.randomUUID().toString().replace("-", "") + toHex(extra);
    }

    public static String sha256Hex(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            return toHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private ShareLink findByRawToken(String rawToken) {
        if (StringUtils.isEmpty(rawToken)) {
            throw new BusinessException(ErrorCode.GONE);
        }
        String hash = sha256Hex(rawToken);
        List<ShareLink> rows = shareLinkMapper.selectList(
                new QueryWrapper<ShareLink>().eq("token_hash", hash).last("LIMIT 1"));
        if (rows == null || rows.isEmpty() || rows.get(0) == null) {
            throw new BusinessException(ErrorCode.GONE);
        }
        return rows.get(0);
    }

    /**
     * Revoked, expired, and exhausted links are gone. Status REVOKED is not a usable link.
     */
    private ShareLink requireUsable(ShareLink link) {
        if (link == null || !AuthzConstants.STATUS_ACTIVE.equals(link.getStatus())) {
            throw new BusinessException(ErrorCode.GONE);
        }
        if (link.getExpiresAt() != null && !link.getExpiresAt().after(new Date())) {
            throw new BusinessException(ErrorCode.GONE);
        }
        if (isExhausted(link)) {
            throw new BusinessException(ErrorCode.GONE);
        }
        return link;
    }

    private static boolean isExhausted(ShareLink link) {
        if (link.getMaxClaims() == null) {
            return false;
        }
        int claimed = link.getClaimedCount() == null ? 0 : link.getClaimedCount().intValue();
        return claimed >= link.getMaxClaims().intValue();
    }

    private void incrementClaims(ShareLink link) {
        int current = link.getClaimedCount() == null ? 0 : link.getClaimedCount().intValue();
        int next = current + 1;
        if (link.getMaxClaims() != null && next > link.getMaxClaims().intValue()) {
            throw new BusinessException(ErrorCode.GONE);
        }
        UpdateWrapper<ShareLink> uw = new UpdateWrapper<ShareLink>();
        uw.eq("id", link.getId())
                .eq("status", AuthzConstants.STATUS_ACTIVE)
                .eq("claimed_count", Integer.valueOf(current));
        if (link.getMaxClaims() != null) {
            uw.lt("claimed_count", link.getMaxClaims());
        }
        uw.set("claimed_count", Integer.valueOf(next));
        int updated = shareLinkMapper.update(null, uw);
        if (updated != 1) {
            throw new BusinessException(ErrorCode.GONE);
        }
        ShareLink fresh = shareLinkMapper.selectById(link.getId());
        if (fresh == null || !AuthzConstants.STATUS_ACTIVE.equals(fresh.getStatus())) {
            throw new BusinessException(ErrorCode.GONE);
        }
        int freshCount = fresh.getClaimedCount() == null ? 0 : fresh.getClaimedCount().intValue();
        if (fresh.getMaxClaims() != null && freshCount > fresh.getMaxClaims().intValue()) {
            throw new BusinessException(ErrorCode.GONE);
        }
        link.setClaimedCount(Integer.valueOf(freshCount));
    }

    /**
     * ACTIVE and rank(existing) &gt;= rank(requested). Rank is VIEWER &lt; EDITOR &lt; OWNER.
     */
    private static boolean isActiveAtLeast(ResourceRelation existing, String requested) {
        if (existing == null || !AuthzConstants.STATUS_ACTIVE.equals(existing.getStatus())) {
            return false;
        }
        return relationRank(existing.getRelation()) >= relationRank(requested);
    }

    private static int relationRank(String relation) {
        if (AuthzConstants.REL_OWNER.equals(relation)) {
            return 3;
        }
        if (AuthzConstants.REL_EDITOR.equals(relation)) {
            return 2;
        }
        if (AuthzConstants.REL_VIEWER.equals(relation)) {
            return 1;
        }
        return 0;
    }

    /**
     * Direct USER relation only. Does not insert organization_member.
     * Caller must skip this when an ACTIVE relation is already equal or higher.
     */
    private void writeUserRelation(ShareLink link, Long userId, String relation, ResourceRelation existing) {
        Date now = new Date();
        if (existing == null) {
            ResourceRelation row = new ResourceRelation();
            row.setOrganizationId(link.getOrganizationId());
            row.setResourceId(link.getResourceId());
            row.setSubjectType(AuthzConstants.SUBJECT_USER);
            row.setSubjectId(userId);
            row.setRelation(relation);
            row.setExpiresAt(null);
            row.setGrantedBy(link.getCreatedBy());
            row.setGrantSource(AuthzConstants.GRANT_SOURCE_INVITATION);
            row.setStatus(AuthzConstants.STATUS_ACTIVE);
            row.setCreatedAt(now);
            row.setRevokedAt(null);
            resourceRelationMapper.insert(row);
            return;
        }
        UpdateWrapper<ResourceRelation> uw = new UpdateWrapper<ResourceRelation>();
        uw.eq("id", existing.getId())
                .set("relation", relation)
                .set("status", AuthzConstants.STATUS_ACTIVE)
                .set("granted_by", link.getCreatedBy())
                .set("grant_source", AuthzConstants.GRANT_SOURCE_INVITATION)
                .set("organization_id", link.getOrganizationId())
                .set("expires_at", null)
                .set("revoked_at", null);
        resourceRelationMapper.update(null, uw);
    }

    private ResourceRelation findUserRelation(Long resourceId, Long userId) {
        List<ResourceRelation> rows = resourceRelationMapper.selectList(
                new QueryWrapper<ResourceRelation>()
                        .eq("resource_id", resourceId)
                        .eq("subject_type", AuthzConstants.SUBJECT_USER)
                        .eq("subject_id", userId)
                        .last("LIMIT 1"));
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        return rows.get(0);
    }

    private ResourceNode requireActiveResource(ShareLink link) {
        if (link.getResourceId() == null) {
            throw new BusinessException(ErrorCode.GONE);
        }
        ResourceNode node = resourceNodeMapper.selectById(link.getResourceId());
        if (node == null || !AuthzConstants.STATUS_ACTIVE.equals(node.getStatus())) {
            throw new BusinessException(ErrorCode.GONE);
        }
        if (link.getOrganizationId() != null
                && node.getOrganizationId() != null
                && !link.getOrganizationId().equals(node.getOrganizationId())) {
            throw new BusinessException(ErrorCode.GONE);
        }
        return node;
    }

    private void requireShare(Long userId, Long organizationId, Long resourceId) {
        AuthorizationDecision decision = authorizationService.check(
                userId, organizationId, resourceId, AuthzConstants.ACTION_SHARE);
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

    private static void rejectIfPurged(ResourceNode node) {
        if (node != null && AuthzConstants.STATUS_PURGED.equals(node.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }

    private static void requireActor(Long organizationId, Long userId) {
        if (organizationId == null || organizationId.longValue() <= 0L
                || userId == null || userId.longValue() <= 0L) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
    }

    private static String normalizeType(String linkType) {
        if (StringUtils.isBlank(linkType)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        String type = linkType.trim();
        if (!AuthzConstants.LINK_PUBLIC_VIEW.equals(type)
                && !AuthzConstants.LINK_CLAIM_VIEW.equals(type)
                && !AuthzConstants.LINK_CLAIM_EDIT.equals(type)) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        return type;
    }

    /** PUBLIC_VIEW and CLAIM_VIEW are VIEWER. CLAIM_EDIT is EDITOR. L1 never stores EDITOR. */
    private static String relationForType(String linkType) {
        if (AuthzConstants.LINK_CLAIM_EDIT.equals(linkType)) {
            return AuthzConstants.REL_EDITOR;
        }
        return AuthzConstants.REL_VIEWER;
    }

    private static String claimRelation(String linkType) {
        if (AuthzConstants.LINK_CLAIM_VIEW.equals(linkType)) {
            return AuthzConstants.REL_VIEWER;
        }
        if (AuthzConstants.LINK_CLAIM_EDIT.equals(linkType)) {
            return AuthzConstants.REL_EDITOR;
        }
        throw new BusinessException(ErrorCode.FORBIDDEN);
    }

    private static String toHex(byte[] bytes) {
        char[] hex = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            hex[i * 2] = HEX[value >>> 4];
            hex[i * 2 + 1] = HEX[value & 0x0f];
        }
        return new String(hex);
    }
}
