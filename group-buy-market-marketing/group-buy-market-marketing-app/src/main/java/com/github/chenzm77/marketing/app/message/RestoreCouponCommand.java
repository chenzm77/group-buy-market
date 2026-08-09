package com.github.chenzm77.marketing.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 退款恢复命令（消费 marketing.command.topic:RestoreCoupon） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RestoreCouponCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundId;
    private Long orderId;
    private Long userCouponId;
    private String reason;
}
