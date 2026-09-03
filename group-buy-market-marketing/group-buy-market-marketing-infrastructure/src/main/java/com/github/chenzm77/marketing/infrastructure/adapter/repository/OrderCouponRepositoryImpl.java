package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.OrderCouponPO;
import org.springframework.stereotype.Repository;
import org.springframework.dao.DuplicateKeyException;

import javax.annotation.Resource;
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
    public void save(OrderCoupon orderCoupon) {
        OrderCouponPO po = toPO(orderCoupon);
        mapper.insertOrderCoupon(po);
        orderCoupon.setId(po.getId());
    }

    @Override
    public boolean saveIfAbsent(OrderCoupon orderCoupon) {
        try {
            save(orderCoupon);
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    @Override
    public int updateStatusCasVersion(Long id, String expectedStatus, String targetStatus, Long expectedVersion) {
        return mapper.updateOrderCouponStatusCas(id, expectedStatus, targetStatus, expectedVersion);
    }

    @Override
    public List<OrderCoupon> findReservedBefore(long beforeSeconds, int limit) {
        List<OrderCouponPO> pos = mapper.selectOrderCouponReservedBefore(beforeSeconds, limit);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private OrderCoupon toEntity(OrderCouponPO p) {
        if (p == null) return null;
        return OrderCoupon.builder()
                .id(p.getId()).orderId(p.getOrderId()).userCouponId(p.getUserCouponId())
                .userId(p.getUserId()).spuId(p.getSpuId()).discountAmountSnapshot(p.getDiscountAmountSnapshot())
                .resourceFingerprint(p.getResourceFingerprint()).status(p.getStatus())
                .cancelReason(p.getCancelReason()).restoreRefundId(p.getRestoreRefundId())
                .version(p.getVersion()).createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    private OrderCouponPO toPO(OrderCoupon c) {
        return OrderCouponPO.builder()
                .id(c.getId()).orderId(c.getOrderId()).userCouponId(c.getUserCouponId())
                .userId(c.getUserId()).spuId(c.getSpuId()).discountAmountSnapshot(c.getDiscountAmountSnapshot())
                .resourceFingerprint(c.getResourceFingerprint()).status(c.getStatus())
                .cancelReason(c.getCancelReason()).restoreRefundId(c.getRestoreRefundId())
                .version(c.getVersion()).createTime(c.getCreateTime()).updateTime(c.getUpdateTime())
                .build();
    }
}
