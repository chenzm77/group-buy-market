package com.github.chenzm77.order.domain.acl;

/**
 * 营销服务防腐层（order → marketing）。
 * preview/reserve/bind/release/query 与创建 Saga 的券预留、绑定、补偿一一对应。
 */
public interface MarketingProvider {

    /**
     * 下单计价前券预览：校验券有效性，返回可抵扣金额（分），不改变券状态。
     * 券不可用（锁定/过期/不匹配）时抛业务异常，禁止静默按原价下单。
     */
    Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount);

    /** 下单前券预留：AVAILABLE→RESERVING，返回可抵扣金额（分）；失败抛业务异常 */
    Long reserveCoupon(String requestId, Long userId, Long userCouponId, Long spuId, Long baseAmount);

    /** 订单落库后绑定：RESERVING→LOCKED；不同 orderId 拒绝 */
    void bindCouponOrder(String requestId, Long orderId);

    /** 撤销券预留：RESERVING/LOCKED→AVAILABLE/EXPIRED */
    void releaseCouponReservation(String requestId, String reason);

    /** 查询券预留的可抵扣金额（分）；无预留返回 null（用于崩溃恢复确定权威券优惠） */
    Long queryCouponReservationDiscount(String requestId);
}
