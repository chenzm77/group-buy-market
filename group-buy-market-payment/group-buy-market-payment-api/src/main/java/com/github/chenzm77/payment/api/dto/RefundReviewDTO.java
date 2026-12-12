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
public class RefundReviewDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String paymentNo;
    private String refundNo;
    private String refundSource;
    private Long amount;
    private long refundVersion;
    private int attempt;
    private String reviewReason;
    private Long updateTime;
}
