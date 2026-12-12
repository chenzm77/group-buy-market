package com.github.chenzm77.payment.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundPaymentCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundNo;
    private String refundSource;
    private long refundVersion;
    private Long orderId;
    private Long refundAmount;
    private String refundReason;
}
