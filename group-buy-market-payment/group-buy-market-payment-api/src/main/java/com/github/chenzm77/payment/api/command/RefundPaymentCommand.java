package com.github.chenzm77.payment.api.command;

import lombok.Getter;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * 退款支付命令（MQ Command）。
 * refund 服务发送给 payment 服务，要求执行资金退款。
 * 定义方：payment 服务（命令处理方）。
 */
@Getter
public class RefundPaymentCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String commandId;
    private final String refundNo;
    private final Long orderId;
    private final String refundReason;
    private final Long requestedAt;

    public RefundPaymentCommand(String refundNo, Long orderId, String refundReason) {
        this.commandId = UUID.randomUUID().toString();
        this.refundNo = refundNo;
        this.orderId = orderId;
        this.refundReason = refundReason;
        this.requestedAt = Instant.now().getEpochSecond();
    }
}
