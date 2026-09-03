package com.github.chenzm77.order.app.integration.outbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2：marketing.command.topic:ReleaseCoupon（按 orderId，券从 OrderCoupon 读取） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReleaseCouponCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String reason;
}
