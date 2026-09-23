package com.feng.documentstore.model.request;

import lombok.Data;

/**
 * @author FengMeng
 * @version 1.0
 * @date 2026/2/1 18:50
 * @description 类功能描述
 */
@Data
public class LoginUserRequest {
    private String studentNumber;
    private String password;
    private String securityCode;
}
