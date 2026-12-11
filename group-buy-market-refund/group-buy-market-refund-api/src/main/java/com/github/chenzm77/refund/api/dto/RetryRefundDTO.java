package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetryRefundDTO implements Serializable {
    private Long refundId;
    private Long version;
}
