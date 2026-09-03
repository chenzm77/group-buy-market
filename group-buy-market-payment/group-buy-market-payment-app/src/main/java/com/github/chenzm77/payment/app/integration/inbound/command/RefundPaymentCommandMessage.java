package com.github.chenzm77.payment.app.integration.inbound.command;

import lombok.Getter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/** 退款支付命令的本地消费模型。 */
@Getter
public class RefundPaymentCommandMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String commandId;
    private final String refundNo;
    private final Long orderId;
    private final String refundReason;
    private final Long requestedAt;

    public RefundPaymentCommandMessage(String refundNo, Long orderId, String refundReason) {
        this.commandId = UUID.randomUUID().toString();
        this.refundNo = refundNo;
        this.orderId = orderId;
        this.refundReason = refundReason;
        this.requestedAt = Instant.now().getEpochSecond();
    }
}