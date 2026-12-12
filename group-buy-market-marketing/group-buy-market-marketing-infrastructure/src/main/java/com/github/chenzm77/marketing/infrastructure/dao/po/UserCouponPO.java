package com.github.chenzm77.marketing.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserCouponPO {
    private Long userCouponId;
    private Long templateId;
    private Long userId;
    private Long spuId;
    private Long discountAmountSnapshot;
    private String status;
    private Long receivedAt;
    private Long validFrom;
    private Long validUntil;
    private String reservationRequestId;
    private Long reservationOrderId;
    private Long reservationExpireTime;
    private Long lockOrderId;
    private Long usedOrderId;
    private String restoreRefundNo;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
