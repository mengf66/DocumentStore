package com.feng.documentstore.model.response;

import lombok.Data;

import java.util.Date;

/**
 * @author FengMeng
 * @version 1.0
 * @date 2026/2/1 19:10
 * @description 类功能描述
 */
@Data
public class SafetyUser {
    /**
     *
     */
    private Long id;

    /**
     * 学号
     */
    private String studentNumber;

    /**
     * 姓名
     */
    private String name;

    /**
     * 性别(0男1女)
     */
    private Integer gender;

    /**
     * 年龄
     */
    private Integer age;

    /**
     * 文档数量
     */
    private String documentNum;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * JWT token
     */
    private String token;
}
