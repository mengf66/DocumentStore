package com.feng.documentstore.model.request;

import java.util.Date;
import lombok.Data;

@Data
public class CreateShareLinkRequest {

    /** PUBLIC_VIEW, CLAIM_VIEW, or CLAIM_EDIT. */
    private String linkType;

    private Date expiresAt;

    /** Null means unlimited. Positive cap; zero and negative are rejected. */
    private Integer maxClaims;
}
