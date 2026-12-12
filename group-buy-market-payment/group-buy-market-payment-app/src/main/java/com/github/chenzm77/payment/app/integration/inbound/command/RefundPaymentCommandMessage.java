package com.github.chenzm77.payment.app.integration.inbound.command;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RefundPaymentCommandMessage implements Serializable {
    private String refundNo;
    private String refundSource;
    private long refundVersion;
    private Long orderId;
    private Long refundAmount;
    private String refundReason;

    /** 渠道命令所需字段，投递时间为可选元数据。 */
    private Long requestedAt;

    public RefundPaymentCommandMessage(String refundNo, String refundSource, long refundVersion, Long orderId, Long refundAmount, String refundReason) {
        this(refundNo, refundSource, refundVersion, orderId, refundAmount, refundReason, null);
    }
}
