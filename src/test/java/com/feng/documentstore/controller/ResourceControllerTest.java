package com.feng.documentstore.controller;

import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;
import com.feng.documentstore.model.request.CreateResourceRequest;
import com.feng.documentstore.service.ResourceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.servlet.http.HttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ResourceControllerTest {

    @Mock
    private ResourceService resourceService;

    @InjectMocks
    private ResourceController resourceController;

    @Test
    void create_missingOrganizationHeader_throwsNullError() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader(ResourceController.ORGANIZATION_HEADER)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> resourceController.create(new CreateResourceRequest(), request));

        assertEquals(ErrorCode.NULL_ERROR, ex.getErrorCode());
        verifyNoInteractions(resourceService);
    }

    @Test
    void create_nonNumericOrganizationHeader_throwsNullError() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("X-Organization-Id")).thenReturn("abc");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> resourceController.create(new CreateResourceRequest(), request));

        assertEquals(ErrorCode.NULL_ERROR, ex.getErrorCode());
        verifyNoInteractions(resourceService);
    }
}
