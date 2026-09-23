package com.feng.documentstore.controller;

import com.feng.documentstore.common.ErrorCode;
import com.feng.documentstore.model.request.LoginUserRequest;
import com.feng.documentstore.model.response.SafetyUser;
import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * @author FengMeng
 * @version 1.0
 * @date 2026/1/29 21:50
 * @description 类功能描述
 */

@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
@Slf4j
public class UserController {

    private final UserService userService;

    @PostMapping("login")
    public R<SafetyUser> login(@RequestBody LoginUserRequest loginUserRequest) {
        if (loginUserRequest == null) {
            return R.failed(ErrorCode.NULL_ERROR);
        }

        // 从请求参数中提取登录信息
        String studentNumber = loginUserRequest.getStudentNumber();
        String password = loginUserRequest.getPassword();
        String securityCode = loginUserRequest.getSecurityCode();

        // 调用UserService的login方法进行登录
        return userService.login(studentNumber, password, securityCode);
    }
}
