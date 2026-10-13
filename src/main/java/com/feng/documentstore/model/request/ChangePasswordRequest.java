package com.feng.documentstore.model.request;

import lombok.Data;

/**
 * Body for POST /user/password. The caller is the JWT user.
 */
@Data
public class ChangePasswordRequest {
    private String oldPassword;
    private String newPassword;
}
