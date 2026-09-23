package com.feng.documentstore.model.request;

import lombok.Data;

@Data
public class CreateResourceRequest {

    private String name;

    private String type;

    private Long parentId;

    private String inheritanceMode;
}
