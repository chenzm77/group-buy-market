package com.github.chenzm77.marketing.domain.ordercoupon.repository;

import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;

import java.util.List;

/** 订单级券分支仓储 */
public interface OrderCouponRepository {

    OrderCoupon findByOrderId(Long orderId);

    OrderCoupon findByOrderIdForUpdate(Long orderId);

    void save(OrderCoupon orderCoupon);

    /** 并发空回滚时尝试插入墓碑；唯一键冲突返回 false。 */
    boolean saveIfAbsent(OrderCoupon orderCoupon);

    int updateStatusCasVersion(Long id, String expectedStatus, String targetStatus, Long expectedVersion);

    List<OrderCoupon> findReservedBefore(long beforeSeconds, int limit);
}
