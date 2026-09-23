package com.feng.documentstore.common;

import com.baomidou.mybatisplus.extension.api.IErrorCode;

/**
 * @author FengMeng
 * @version 1.0
 * @date 2026/2/1 19:00
 * @description 类功能描述
 */
public enum ErrorCode implements IErrorCode {

//    空参数错误
    NULL_ERROR(4000, "请求参数错误", "请求参数为空"),
//    用户类错误
    USER_UNEXIST(4101, "账号密码错误", "用户不存在"),

    USER_PASSWORD_ERROR(4102, "账号密码错误", "密码错误"),

    USER_SECURITY_CODE_ERROR(4103, "验证码错误", "验证码错误"),

    USER_LOCKED_FOR_RETRY(4111, "重试次数超过限制", "重试次数超过限制"),

    UNAUTHORIZED(4010, "未认证", "未认证"),

    FORBIDDEN(4030, "无权限", "无权限"),

    NOT_FOUND(4040, "资源不存在", "资源不存在"),

    CONFLICT(4090, "状态冲突", "状态冲突"),

    GONE(4100, "已失效", "链接或资源已失效");

    /**
     * 状态码信息
     */
    private final int code;

    /**
     * 错误信息
     */
    private final String message;

    /**
     * 错误描述
     */
    private final String description;

    ErrorCode(int code, String message, String description) {
        this.code = code;
        this.message = message;
        this.description = description;
    }

    @Override
    public long getCode() {
        return code;
    }

    @Override
    public String getMsg() {
        return message;
    }


    public String getDescription() {
        return description;
    }
}
