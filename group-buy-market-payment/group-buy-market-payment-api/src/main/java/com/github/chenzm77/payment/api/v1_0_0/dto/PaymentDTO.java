package com.github.chenzm77.payment.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long paymentId;
    private Long orderId;
    private String paymentNo;
    private String channel;
    private Long amount;
    private String subject;
    private String payForm;
    private String payUrl;
    private String status;
    private String channelOrderNo;
    private String channelResponse;
    private Long callbackTime;
    private Long createTime;
    private Long updateTime;
}
