package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 退款审批通过事实（消费 refund.event.topic:RefundApproved 的本地模型，Schema 归 refund） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundApprovedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundId;
    private String refundNo;
    private Long orderId;
    private Long userId;
    private Long approveUserId;
}
