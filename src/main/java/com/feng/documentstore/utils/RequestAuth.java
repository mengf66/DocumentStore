package com.feng.documentstore.utils;

import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.exception.BusinessException;

import javax.servlet.http.HttpServletRequest;

/**
 * Reads auth context set by JwtInterceptor.
 */
public final class RequestAuth {

    private RequestAuth() {
    }

    public static Long userId(HttpServletRequest request) {
        if (request == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        Object attr = request.getAttribute("userId");
        if (!(attr instanceof Long)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return (Long) attr;
    }
}
