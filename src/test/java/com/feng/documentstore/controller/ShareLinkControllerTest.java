package com.feng.documentstore.controller;

import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.common.AuthzConstants;
import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.model.request.CreateShareLinkRequest;
import com.feng.documentstore.model.response.PublicResourceView;
import com.feng.documentstore.service.ShareLinkService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.servlet.http.HttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShareLinkControllerTest {

    @Mock
    private ShareLinkService shareLinkService;

    @InjectMocks
    private ShareLinkController controller;

    @Test
    void create_missingOrganizationHeader_throwsNullError() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader(ResourceController.ORGANIZATION_HEADER)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> controller.create(5L, new CreateShareLinkRequest(), request));

        assertEquals(ErrorCode.NULL_ERROR, ex.getErrorCode());
        verifyNoInteractions(shareLinkService);
    }

    @Test
    void publicView_expired_returnsFailedNotStackTrace() {
        when(shareLinkService.readPublic("expired", AuthzConstants.ACTION_READ))
                .thenThrow(new BusinessException(ErrorCode.GONE));

        R<PublicResourceView> result = controller.publicView("expired");

        assertFalse(result.ok());
        assertEquals(ErrorCode.GONE.getCode(), result.getCode());
        assertEquals(ErrorCode.GONE.getMsg(), result.getMsg());
    }

    @Test
    void publicView_unexpected_returnsFailed() {
        when(shareLinkService.readPublic("boom", AuthzConstants.ACTION_READ))
                .thenThrow(new IllegalStateException("no stack to client"));

        R<PublicResourceView> result = controller.publicView("boom");

        assertFalse(result.ok());
        assertEquals(ErrorCode.GONE.getCode(), result.getCode());
    }

    @Test
    void claim_missingUserId_throwsUnauthorized() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getAttribute("userId")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> controller.claim("claim-token", request));

        assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
        verifyNoInteractions(shareLinkService);
    }

    @Test
    void claim_withUserId_doesNotRequireOrganizationHeader() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getAttribute("userId")).thenReturn(8L);

        controller.claim("claim-token", request);

        verify(shareLinkService).claim(8L, "claim-token");
    }
}
