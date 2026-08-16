package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.infrastructure.dao.OrderMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;

@Repository
public class OrderRepositoryImpl implements OrderRepository {

    @Resource
    private OrderMapper orderMapper;

    @Override
    public Order findByRequestId(String requestId) {
        return toEntity(orderMapper.selectByRequestId(requestId));
    }

    @Override
    public Order findById(Long orderId) {
        return toEntity(orderMapper.selectById(orderId));
    }

    @Override
    public void save(Order order) {
        OrderPO po = toPO(order);
        orderMapper.insert(po);
        // MyBatis writes the generated key to the PO passed to the mapper. The
        // domain object must receive it because the Saga immediately persists it.
        order.setId(po.getId());
    }

    @Override
    public int casUpdateStatus(Long orderId, String fromStatus, String toStatus) {
        return orderMapper.casUpdateStatus(orderId, fromStatus, toStatus);
    }

    @Override
    public int casUpdateStatusIn(Long orderId, java.util.Collection<String> fromStatuses, String toStatus) {
        return orderMapper.casUpdateStatusIn(orderId, fromStatuses, toStatus);
    }

    private Order toEntity(OrderPO po) {
        if (po == null) {
            return null;
        }
        return Order.builder()
                .id(po.getId()).requestId(po.getRequestId()).userId(po.getUserId())
                .orderType(po.getOrderType()).spuId(po.getSpuId()).skuId(po.getSkuId())
                .activityId(po.getActivityId()).teamId(po.getTeamId()).teamMemberId(po.getTeamMemberId())
                .quantity(po.getQuantity()).amount(po.getAmount())
                .originalAmount(po.getOriginalAmount()).activityDiscountAmount(po.getActivityDiscountAmount())
                .couponDiscountAmount(po.getCouponDiscountAmount()).payableAmount(po.getPayableAmount())
                .priceRuleVersion(po.getPriceRuleVersion()).priceSnapshotJson(po.getPriceSnapshotJson())
                .version(po.getVersion()).addressId(po.getAddressId()).userCouponId(po.getUserCouponId())
                .status(po.getStatus()).createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private OrderPO toPO(Order order) {
        OrderPO po = new OrderPO();
        po.setId(order.getId());
        po.setRequestId(order.getRequestId());
        po.setUserId(order.getUserId());
        po.setOrderType(order.getOrderType());
        po.setSpuId(order.getSpuId());
        po.setSkuId(order.getSkuId());
        po.setActivityId(order.getActivityId());
        po.setTeamId(order.getTeamId());
        po.setTeamMemberId(order.getTeamMemberId());
        po.setQuantity(order.getQuantity());
        po.setAmount(order.getAmount());
        po.setOriginalAmount(order.getOriginalAmount());
        po.setActivityDiscountAmount(order.getActivityDiscountAmount());
        po.setCouponDiscountAmount(order.getCouponDiscountAmount());
        po.setPayableAmount(order.getPayableAmount());
        po.setPriceRuleVersion(order.getPriceRuleVersion());
        po.setPriceSnapshotJson(order.getPriceSnapshotJson());
        po.setVersion(order.getVersion());
        po.setAddressId(order.getAddressId());
        po.setUserCouponId(order.getUserCouponId());
        po.setStatus(order.getStatus());
        po.setCreateTime(order.getCreateTime());
        po.setUpdateTime(order.getUpdateTime());
        return po;
    }
}
