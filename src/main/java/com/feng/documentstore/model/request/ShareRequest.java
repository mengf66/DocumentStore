package com.feng.documentstore.model.request;

import lombok.Data;

@Data
public class ShareRequest {

    private Long userId;

    /** VIEWER, EDITOR, or OWNER. */
    private String relation;
}
