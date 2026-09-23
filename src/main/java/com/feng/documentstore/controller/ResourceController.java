package com.feng.documentstore.controller;

import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.model.domain.ResourceNode;
import com.feng.documentstore.model.domain.ResourceRelation;
import com.feng.documentstore.model.request.CreateResourceRequest;
import com.feng.documentstore.model.request.MoveRequest;
import com.feng.documentstore.model.request.RenameRequest;
import com.feng.documentstore.model.request.ShareRequest;
import com.feng.documentstore.service.ResourceService;
import com.feng.documentstore.utils.RequestAuth;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * Resource tree, recycle-bin, and direct ACL HTTP APIs. Organization is header {@code X-Organization-Id} only.
 */
@RestController
@RequestMapping("/resources")
@RequiredArgsConstructor
public class ResourceController {

    public static final String ORGANIZATION_HEADER = "X-Organization-Id";

    private final ResourceService resourceService;

    @PostMapping
    public R<Long> create(@RequestBody CreateResourceRequest body, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        if (body == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        Long id = resourceService.create(
                organizationId, userId, body.getName(), body.getType(), body.getParentId(), body.getInheritanceMode());
        return R.ok(id);
    }

    @GetMapping("/{id}")
    public R<ResourceNode> get(@PathVariable Long id, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        return R.ok(resourceService.get(organizationId, userId, id));
    }

    @GetMapping("/{id}/children")
    public R<List<ResourceNode>> children(@PathVariable Long id, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        return R.ok(resourceService.listChildren(organizationId, userId, id));
    }

    @PatchMapping("/{id}")
    public R<Void> rename(@PathVariable Long id, @RequestBody RenameRequest body, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        String name = body == null ? null : body.getName();
        resourceService.rename(organizationId, userId, id, name);
        return R.ok(null);
    }

    @PostMapping("/{id}/move")
    public R<Void> move(@PathVariable Long id, @RequestBody MoveRequest body, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        Long parentId = body == null ? null : body.getParentId();
        resourceService.move(organizationId, userId, id, parentId);
        return R.ok(null);
    }

    @PostMapping("/{id}/trash")
    public R<Void> trash(@PathVariable Long id, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        resourceService.trash(organizationId, userId, id);
        return R.ok(null);
    }

    @PostMapping("/{id}/restore")
    public R<Void> restore(@PathVariable Long id, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        resourceService.restore(organizationId, userId, id);
        return R.ok(null);
    }

    @DeleteMapping("/{id}/purge")
    public R<Void> purge(@PathVariable Long id, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        resourceService.purge(organizationId, userId, id);
        return R.ok(null);
    }

    @PostMapping("/{id}/acl")
    public R<Void> share(@PathVariable Long id, @RequestBody ShareRequest body, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        if (body == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        resourceService.share(organizationId, userId, id, body.getUserId(), body.getRelation());
        return R.ok(null);
    }

    @DeleteMapping("/{id}/acl/{userId}")
    public R<Void> revokeShare(@PathVariable Long id, @PathVariable Long userId, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long actorUserId = RequestAuth.userId(request);
        resourceService.revokeShare(organizationId, actorUserId, id, userId);
        return R.ok(null);
    }

    @GetMapping("/{id}/acl")
    public R<List<ResourceRelation>> listAcl(@PathVariable Long id, HttpServletRequest request) {
        Long organizationId = organizationId(request);
        Long userId = RequestAuth.userId(request);
        return R.ok(resourceService.listAcl(organizationId, userId, id));
    }

    /**
     * Missing or non-positive header is a bad request, not a missing resource.
     */
    private static Long organizationId(HttpServletRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.NULL_ERROR);
        }
        String raw = request.getHeader(ORGANIZATION_HEADER);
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
