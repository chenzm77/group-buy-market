package com.github.chenzm77.marketing.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCouponPO {
    private Long id;
    private Long orderId;
    private Long userCouponId;
    private Long userId;
    private Long spuId;
    private Long discountAmountSnapshot;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private String restoreRefundId;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
