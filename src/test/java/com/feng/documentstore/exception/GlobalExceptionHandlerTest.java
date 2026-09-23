package com.feng.documentstore.exception;

import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.common.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleBusinessException_mapsErrorCode() {
        R<?> result = handler.handleBusinessException(new BusinessException(ErrorCode.FORBIDDEN));
        assertFalse(result.ok());
        assertEquals(ErrorCode.FORBIDDEN.getCode(), result.getCode());
        assertEquals(ErrorCode.FORBIDDEN.getMsg(), result.getMsg());
    }
}
