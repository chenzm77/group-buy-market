package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RejectRefundCommandDTO implements Serializable {
    private Long refundId;
    private Long version;
    private String rejectReason;
}
