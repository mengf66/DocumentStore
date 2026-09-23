package com.feng.documentstore.service;

import com.feng.documentstore.model.domain.ResourceNode;

import java.util.List;

/**
 * 资源树 CRUD 与回收站。
 */
public interface ResourceService {

    Long create(Long organizationId, Long userId, String name, String type, Long parentId, String inheritanceMode);

    ResourceNode get(Long organizationId, Long userId, Long resourceId);

    List<ResourceNode> listChildren(Long organizationId, Long userId, Long parentId);

    void rename(Long organizationId, Long userId, Long resourceId, String name);

    /**
     * Move within the same space. v1 has no MOVE action: EDIT on the node and CREATE_CHILD on the destination.
     */
    void move(Long organizationId, Long userId, Long resourceId, Long newParentId);

    void trash(Long organizationId, Long userId, Long resourceId);

    void restore(Long organizationId, Long userId, Long resourceId);

    void purge(Long organizationId, Long userId, Long resourceId);
}
