package com.github.chenzm77.order.app.integration.inbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 未支付超时关单命令的本地消费模型。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CancelUnpaidOrderCommandMessage implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long orderId;
    private String expectedStatus;
    private Long deadlineAt;
}