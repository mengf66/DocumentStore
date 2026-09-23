package com.feng.documentstore.model.response;

import lombok.Data;

/**
 * L2 claim result. Membership is not granted; only a direct USER relation is written.
 */
@Data
public class ShareClaimResult {

    private Long organizationId;

    private Long resourceId;

    private String relation;
}
