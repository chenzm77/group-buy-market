package com.github.chenzm77.order.app.integration.outbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 系统退款命令（发送 refund.command.topic:CreateSystemRefund 的本地模型，Schema 归 refund）。
 * 用于拼团失败等非用户主动发起的退款。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSystemRefundCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private Long orderId;
    private Long userId;
    private Long refundAmount;
    private String reason;
    private String sourceBizId;
}
