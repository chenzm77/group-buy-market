package com.github.chenzm77.fulfillment.api.command;

import lombok.Getter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * 创建履约单命令（MQ Command）。
 * 订单服务在订单进入 WAIT_SHIP 后发送。
 * 定义方：fulfillment 服务（命令处理方）。
 */
@Getter
public class CreateFulfillmentCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String commandId;
    private final Long orderId;
    private final Long requestedAt;

    public CreateFulfillmentCommand(Long orderId) {
        this.commandId = UUID.randomUUID().toString();
        this.orderId = orderId;
        this.requestedAt = Instant.now().getEpochSecond();
    }
}
