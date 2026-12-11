package com.github.chenzm77.order.app.acl;

import java.util.concurrent.CompletableFuture;

/**
 * 营销服务防腐层（order → marketing）。
 * preview 用于冻结报价；Try 使用 orderId 作为唯一业务键。
 */
public interface MarketingProvider {

    /**
     * 下单计价前券预览：校验券有效性，返回可抵扣金额（分），不改变券状态。
     * 券不可用（锁定/过期/不匹配）时抛业务异常，禁止静默按原价下单。
     */
    Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount);

    /** TCC Try：按 orderId 预留券；Order 再断言优惠等于冻结报价 */
    CompletableFuture<CouponTryResult> tryReserveOrderCouponAsync(
            Long orderId, Long userId, Long userCouponId, Long spuId,
            Long baseAmount, Long expectedDiscountAmount);

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    class CouponTryResult {
        private Long orderId;
        private Long userCouponId;
        private Long discountAmount;
        private String status;
    }
}
