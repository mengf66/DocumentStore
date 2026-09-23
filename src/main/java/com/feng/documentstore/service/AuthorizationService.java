package com.feng.documentstore.service;

import com.feng.documentstore.model.response.AuthorizationDecision;

/**
 * 已登录用户的资源动作判定。
 */
public interface AuthorizationService {

    /**
     * 判定 user 在 organization 下对 resource 是否可执行 action。
     */
    AuthorizationDecision check(Long userId, Long organizationId, Long resourceId, String action);

    /**
     * {@link #check} 的布尔包装。
     */
    boolean can(Long userId, Long organizationId, Long resourceId, String action);
}
