package com.github.chenzm77.payment.api.dto;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentDecisionDTO implements Serializable {
    public enum Status { PAID, UNPAID, UNKNOWN }

    private Status status;
    private String paymentNo;
    private Long paidAmount;
    private String channel;
    private Long paidAt;
}
