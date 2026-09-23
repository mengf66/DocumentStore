package com.feng.documentstore.exception;

import com.feng.documentstore.common.ErrorCode;

/**
 * 业务异常，携带 ErrorCode 供上层转换为 R.failed。
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode != null ? errorCode.getMsg() : null);
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
