package com.feng.documentstore.service;

import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.model.domain.User;
import com.baomidou.mybatisplus.extension.service.IService;
import com.feng.documentstore.model.response.SafetyUser;

/**
* @author Lenovo
* @description 针对表【user】的数据库操作Service
* @createDate 2026-01-29 21:46:34
*/
public interface UserService extends IService<User> {

    public R<SafetyUser> login(String studentNumber, String password, String securityCode);

    /**
     * Minimal register: no org membership. Login name goes in student_number.
     */
    R<SafetyUser> register(String studentNumber, String password, String name);

    /**
     * Verifies the old password, stores a new BCrypt hash, and bumps token_version (all sessions end).
     */
    R<Void> changePassword(Long userId, String oldPassword, String newPassword);

    /**
     * Bumps token_version so every issued JWT for this user is rejected.
     */
    R<Void> logoutAll(Long userId);
}
