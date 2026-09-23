package com.feng.documentstore.service;

import com.feng.documentstore.model.response.PublicResourceView;
import com.feng.documentstore.model.response.ShareClaimResult;
import com.feng.documentstore.model.response.ShareLinkCreated;

import java.util.Date;

/**
 * L1 公开只读与 L2 认领。库中只存 token 的 SHA-256 hex，明文只在创建响应返回一次。
 */
public interface ShareLinkService {

    /**
     * Requires SHARE. linkType is PUBLIC_VIEW, CLAIM_VIEW, or CLAIM_EDIT.
     */
    ShareLinkCreated create(Long organizationId, Long actorUserId, Long resourceId,
                            String linkType, Date expiresAt, Integer maxClaims);

    /**
     * Sets status REVOKED. Requires SHARE.
     */
    void revoke(Long organizationId, Long actorUserId, Long resourceId, Long linkId);

    /**
     * L1. Only READ is allowed. EDIT and every other action are forbidden.
     * Expired, revoked, or exhausted links deny.
     * When {@code max_claims} is set, {@code claimed_count} is the use count and a successful READ increments it.
     * Null {@code max_claims} is unlimited and does not increment.
     */
    PublicResourceView readPublic(String rawToken, String action);

    /**
     * L2. CLAIM_VIEW writes USER VIEWER; CLAIM_EDIT writes USER EDITOR.
     * Increments claimed_count only when the grant is new or an upgrade.
     * An ACTIVE USER relation of equal or higher rank (VIEWER &lt; EDITOR &lt; OWNER) is left unchanged.
     * Does not add organization membership.
     */
    ShareClaimResult claim(Long userId, String rawToken);
}
