package com.github.chenzm77.refund.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 系统退款命令（refund.command.topic:CreateSystemRefund，本服务定义，Schema 归 refund） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSystemRefundMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private Long orderId;
    private Long userId;
    private Long refundAmount;
    private String reason;
    private String sourceBizId;
}
