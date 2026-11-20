package com.github.chenzm77.order.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    // userId 由网关通过 RpcContext 透传，不在 DTO 中传递
    private Long spuId;
    /** v2.1 TCC：多 SKU 明细（一单一 SPU、多 SKU、同 SKU 合并）；不允许为空 */
    private List<CreateOrderItemDTO> items;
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
