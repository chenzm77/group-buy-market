package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.OrderCouponPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderCouponRepositoryImpl implements OrderCouponRepository {

    @Resource
    private MarketingMapper mapper;

    @Override
    public OrderCoupon findByOrderId(Long orderId) {
        return toEntity(mapper.selectOrderCouponByOrderId(orderId));
    }

    @Override
    public OrderCoupon findByOrderIdForUpdate(Long orderId) {
        return toEntity(mapper.selectOrderCouponByOrderIdForUpdate(orderId));
    }

    @Override
    public OrderCoupon createOrLock(OrderCoupon proposed) {
        mapper.insertOrLockOrderCoupon(toPO(proposed));
        return findByOrderIdForUpdate(proposed.getOrderId());
    }

    @Override
    public int updateStatus(OrderCoupon branch, String expectedStatus) {
        return mapper.updateOrderCouponStatusCas(toPO(branch), expectedStatus);
    }

    @Override
    public List<OrderCoupon> findReservedBefore(long beforeSeconds, Long afterCreatedAt, Long afterOrderId, int limit) {
        List<OrderCouponPO> pos = mapper.selectOrderCouponReservedBefore(beforeSeconds, afterCreatedAt, afterOrderId, limit);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private OrderCoupon toEntity(OrderCouponPO p) {
        if (p == null) return null;
        return OrderCoupon.builder()
                .orderId(p.getOrderId()).userCouponId(p.getUserCouponId())
                .userId(p.getUserId()).spuId(p.getSpuId()).discountAmountSnapshot(p.getDiscountAmountSnapshot())
                .resourceFingerprint(p.getResourceFingerprint()).status(p.getStatus())
                .cancelReason(p.getCancelReason()).restoreRefundId(p.getRestoreRefundId())
                .version(p.getVersion()).createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    private OrderCouponPO toPO(OrderCoupon c) {
        return OrderCouponPO.builder()
                .orderId(c.getOrderId()).userCouponId(c.getUserCouponId())
                .userId(c.getUserId()).spuId(c.getSpuId()).discountAmountSnapshot(c.getDiscountAmountSnapshot())
                .resourceFingerprint(c.getResourceFingerprint()).status(c.getStatus())
                .cancelReason(c.getCancelReason()).restoreRefundId(c.getRestoreRefundId())
                .version(c.getVersion()).createTime(c.getCreateTime()).updateTime(c.getUpdateTime())
                .build();
    }
}
