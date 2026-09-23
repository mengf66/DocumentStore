package com.feng.documentstore.model.response;

import lombok.Data;

/**
 * L1 read DTO. There is no document body store yet.
 */
@Data
public class PublicResourceView {

    public static final String CONTENT_PLACEHOLDER = "placeholder";

    private Long id;

    private String name;

    private String type;

    private String contentPlaceholder;
}
