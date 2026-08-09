package com.github.chenzm77.order.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    // userId 由网关通过 RpcContext 透传，不在 DTO 中传递
    private Long spuId;
    private Long skuId;
    private Integer quantity;
    /**
     * v2.1：客户端期望应付金额（可选）。仅用于发现页面价格与服务端权威报价不一致；
     * 服务端始终重算，不一致返回 PRICE_CHANGED + 最新 quote，不创建任何资源预留。
     */
    private Long expectedPayableAmount;
    private Long addressId;
    private String orderType;       // NORMAL / GROUP_BUY
    private Long activityId;        // 拼团订单必填
    private Long teamId;            // 参团必填，开团为空
    private String groupAction;     // OPEN_TEAM / JOIN_TEAM
    /** v2.1：用户选择的券（可选） */
    private Long userCouponId;
}
