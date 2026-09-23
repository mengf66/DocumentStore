package com.feng.documentstore.model.response;

import lombok.Data;

/**
 * Create response. {@code token} is the raw secret and is returned only here.
 */
@Data
public class ShareLinkCreated {

    private Long id;

    private String token;
}
