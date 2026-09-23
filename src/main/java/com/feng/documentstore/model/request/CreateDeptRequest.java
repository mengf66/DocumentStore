package com.feng.documentstore.model.request;

import lombok.Data;

@Data
public class CreateDeptRequest {
    private String name;
    private Long parentId;
}
