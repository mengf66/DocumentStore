package com.feng.documentstore.service.impl;

import com.feng.documentstore.mapper.AuditEventMapper;
import com.feng.documentstore.model.domain.AuditEvent;
import com.feng.documentstore.service.AuditService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

/**
 * First-version audit is synchronous insert. Never rethrows.
 */
@Service
@Slf4j
public class AuditServiceImpl implements AuditService {

    @Autowired
    private AuditEventMapper auditEventMapper;

    /**
     * REQUIRES_NEW so a DENY/SUCCESS row commits even if the caller's @Transactional
     * later rolls back (e.g. BusinessException after AuthorizationService DENY audit).
     * Callers must go through the Spring proxy (other beans), not this.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long organizationId, Long actorUserId, String action, Long resourceId,
                       String result, String reasonCode) {
        try {
            AuditEvent event = new AuditEvent();
            event.setOrganizationId(organizationId);
            event.setActorUserId(actorUserId);
            event.setAction(action);
            event.setResourceId(resourceId);
            event.setResult(result);
            event.setReasonCode(reasonCode);
            event.setIp(null);
            event.setCreatedAt(new Date());
            auditEventMapper.insert(event);
        } catch (Exception ex) {
            log.warn("audit_event insert failed action={} resourceId={} result={}: {}",
                    action, resourceId, result, ex.toString());
        }
    }
}
