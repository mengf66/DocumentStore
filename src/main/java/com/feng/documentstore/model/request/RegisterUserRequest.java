package com.feng.documentstore.model.request;

import lombok.Data;

/**
 * Minimal registration body for claim-link (L2) external users.
 */
@Data
public class RegisterUserRequest {
    /**
     * Login name stored in user.student_number (may be email or phone string; no separate email column).
     */
    private String studentNumber;
    private String password;
    private String name;
}
