package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QueryRefundRequestDTO implements Serializable {
    private Long refundId;
    private Long orderId;
    private String refundNo;
}
