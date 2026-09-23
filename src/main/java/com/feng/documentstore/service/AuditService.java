package com.feng.documentstore.service;

/**
 * Lightweight append-only audit. Failures must not break the business action.
 */
public interface AuditService {

    /**
     * Synchronous insert into audit_event. Swallows insert errors after logging.
     * IP and optional columns are left null when not supplied.
     *
     * @param actorUserId nullable (e.g. L1 public read)
     * @param reasonCode  nullable
     */
    void record(Long organizationId, Long actorUserId, String action, Long resourceId,
                String result, String reasonCode);
}
