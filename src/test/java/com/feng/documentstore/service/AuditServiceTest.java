package com.feng.documentstore.service;

import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.mapper.AuditEventMapper;
import com.feng.documentstore.model.domain.AuditEvent;
import com.feng.documentstore.service.impl.AuditServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    private AuditEventMapper auditEventMapper;

    @InjectMocks
    private AuditServiceImpl auditService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(auditService, "auditEventMapper", auditEventMapper);
    }

    @Test
    void record_callsMapperInsert_withCoreFields() {
        when(auditEventMapper.insert(any(AuditEvent.class))).thenReturn(1);

        auditService.record(10L, 2L, AuthzConstants.ACTION_SHARE, 200L,
                AuthzConstants.RESULT_ALLOW, "ALLOWED_BY_DIRECT_RELATION");

        ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditEventMapper).insert(captor.capture());
        AuditEvent saved = captor.getValue();
        assertEquals(Long.valueOf(10L), saved.getOrganizationId());
        assertEquals(Long.valueOf(2L), saved.getActorUserId());
        assertEquals(AuthzConstants.ACTION_SHARE, saved.getAction());
        assertEquals(Long.valueOf(200L), saved.getResourceId());
        assertEquals(AuthzConstants.RESULT_ALLOW, saved.getResult());
        assertEquals("ALLOWED_BY_DIRECT_RELATION", saved.getReasonCode());
        assertNull(saved.getIp());
        assertNotNull(saved.getCreatedAt());
    }

    @Test
    void record_insertException_isSwallowed() {
        doThrow(new RuntimeException("db down")).when(auditEventMapper).insert(any(AuditEvent.class));

        assertDoesNotThrow(() -> auditService.record(
                10L, null, AuthzConstants.AUDIT_SHARE_LINK_PUBLIC_READ, 200L,
                AuthzConstants.RESULT_SUCCESS, null));

        verify(auditEventMapper).insert(any(AuditEvent.class));
    }

    @Test
    void record_usesRequiresNewSoCallerRollbackDoesNotDropAudit() throws Exception {
        Method method = AuditServiceImpl.class.getMethod(
                "record", Long.class, Long.class, String.class, Long.class, String.class, String.class);
        Transactional tx = method.getAnnotation(Transactional.class);
        assertNotNull(tx);
        assertEquals(Propagation.REQUIRES_NEW, tx.propagation());
    }
}
