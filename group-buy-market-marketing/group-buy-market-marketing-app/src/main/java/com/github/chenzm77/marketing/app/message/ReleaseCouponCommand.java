package com.github.chenzm77.marketing.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 取消释放命令（消费 marketing.command.topic:ReleaseCoupon） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReleaseCouponCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userCouponId;
    private String reason;
}
