package com.feng.documentstore.exception;

import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.common.ErrorCode;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps domain BusinessException to R.failed(ErrorCode).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public R<?> handleBusinessException(BusinessException ex) {
        ErrorCode errorCode = ex.getErrorCode();
        if (errorCode == null) {
            return R.failed(ErrorCode.NULL_ERROR);
        }
        return R.failed(errorCode);
    }
}
