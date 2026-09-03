package com.github.chenzm77.refund.app.integration.outbound.command;

import lombok.Getter;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * 退款支付命令（MQ Command）。
 * refund 服务发送给 payment 服务，要求执行资金退款。
 * 定义方：payment 服务（命令处理方），此处定义在 refund-api 方便调用方使用。
 */
@Getter
public class RefundPaymentCommand implements Serializable {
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
