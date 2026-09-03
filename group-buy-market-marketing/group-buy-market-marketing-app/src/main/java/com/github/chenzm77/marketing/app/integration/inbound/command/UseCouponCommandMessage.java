package com.github.chenzm77.marketing.app.integration.inbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 支付核销命令（消费 marketing.command.topic:UseCoupon） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UseCouponCommandMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long usedAt;
}
