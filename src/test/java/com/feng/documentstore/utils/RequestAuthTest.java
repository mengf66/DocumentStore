package com.feng.documentstore.utils;

import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RequestAuthTest {

    @Test
    void userId_readsLongAttribute() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute("userId", 42L);
        assertEquals(42L, RequestAuth.userId(request));
    }

    @Test
    void userId_missingAttribute_throwsUnauthorized() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        BusinessException ex = assertThrows(BusinessException.class, () -> RequestAuth.userId(request));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
    }

    @Test
    void userId_wrongType_throwsUnauthorized() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute("userId", "42");
        BusinessException ex = assertThrows(BusinessException.class, () -> RequestAuth.userId(request));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
    }
}
