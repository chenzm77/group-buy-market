package com.github.chenzm77.marketing.domain.ordercoupon.repository;

import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;

import java.util.List;

/** 订单级券分支仓储 */
public interface OrderCouponRepository {

    OrderCoupon findByOrderId(Long orderId);

    OrderCoupon findByOrderIdForUpdate(Long orderId);

    /** 首次插入，否则保留已有分支；在调用方事务持有该订单的排他锁并读取最新状态。 */
    OrderCoupon createOrLock(OrderCoupon proposed);

    int updateStatus(OrderCoupon branch, String expectedStatus);

    List<OrderCoupon> findReservedBefore(long beforeSeconds, Long afterCreatedAt, Long afterOrderId, int limit);
}
