package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreationSagaPO {
    private Long id;
    private String requestId;
    private Long orderId;
    private Long userId;
    private String orderType;
    private Long orderInventoryId;
    private Long teamId;
    private Long teamMemberId;
    private Long userCouponId;
    private String lastCompletedStep;
    private String status;
    private String requestFingerprint;
    private String lastError;
    private Integer retryCount;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
