package com.feng.documentstore.controller;

import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.model.request.CreateShareLinkRequest;
import com.feng.documentstore.model.response.PublicResourceView;
import com.feng.documentstore.model.response.ShareClaimResult;
import com.feng.documentstore.model.response.ShareLinkCreated;
import com.feng.documentstore.service.ShareLinkService;
import com.feng.documentstore.utils.RequestAuth;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;

/**
 * Share-link HTTP APIs. Create and revoke require {@code X-Organization-Id}.
 * Public read has no JWT. Claim requires JWT and does not read the organization header.
 */
@RestController
@RequiredArgsConstructor
public class ShareLinkController {

    private final ShareLinkService shareLinkService;

    @PostMapping("/resources/{id}/share-links")
    public R<ShareLinkCreated> create(@PathVariable("id") Long id,
                                      @RequestBody CreateShareLinkRequest body,
                                      HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        if (body == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        ShareLinkCreated created = shareLinkService.create(
                organizationId, userId, id, body.getLinkType(), body.getExpiresAt(), body.getMaxClaims());
        return R.ok(created);
    }

    @PostMapping("/resources/{id}/share-links/{linkId}/revoke")
    public R<Void> revoke(@PathVariable("id") Long id,
                          @PathVariable("linkId") Long linkId,
                          HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        shareLinkService.revoke(organizationId, userId, id, linkId);
        return R.ok(null);
    }

    /**
     * No JWT. Business failures become {@code R.failed}, not a stack trace.
     */
    @GetMapping("/share/public/{token}")
    public R<PublicResourceView> publicView(@PathVariable("token") String token) {
        try {
            return R.ok(shareLinkService.readPublic(token, AuthzConstants.ACTION_READ));
        } catch (BusinessException ex) {
            ErrorCode code = ex.getErrorCode() == null ? ErrorCode.GONE : ex.getErrorCode();
            return R.failed(code);
        } catch (RuntimeException ex) {
            return R.failed(ErrorCode.GONE);
        }
    }

    /**
     * JWT required. Missing userId is UNAUTHORIZED. Path is not excluded from JwtInterceptor.
     */
    @PostMapping("/share/claim/{token}")
    public R<ShareClaimResult> claim(@PathVariable("token") String token, HttpServletRequest request) {
        Long userId = RequestAuth.userId(request);
        return R.ok(shareLinkService.claim(userId, token));
    }

    private static Long organizationId(HttpServletRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        String raw = request.getHeader(ResourceController.ORGANIZATION_HEADER);
        if (raw == null || raw.trim().isEmpty()) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        try {
            long parsed = Long.parseLong(raw.trim());
            if (parsed <= 0L) {
                throw new BusinessException(ErrorCode.NULL_ERROR);
            }
            return Long.valueOf(parsed);
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
    }
}
