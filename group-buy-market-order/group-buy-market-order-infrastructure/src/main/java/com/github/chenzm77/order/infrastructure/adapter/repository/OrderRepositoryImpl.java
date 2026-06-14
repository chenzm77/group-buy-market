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
        OrderPO po = orderMapper.selectByRequestId(requestId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public Order findById(Long orderId) {
        OrderPO po = orderMapper.selectById(orderId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(Order order) {
        orderMapper.insert(toPO(order));
    }

    @Override
    public int casUpdateStatus(Long orderId, String fromStatus, String toStatus) {
        return orderMapper.casUpdateStatus(orderId, fromStatus, toStatus);
    }

    private Order toEntity(OrderPO po) {
        return Order.builder()
                .id(po.getId()).requestId(po.getRequestId()).userId(po.getUserId())
                .orderType(po.getOrderType()).spuId(po.getSpuId()).skuId(po.getSkuId())
                .activityId(po.getActivityId()).teamId(po.getTeamId()).teamMemberId(po.getTeamMemberId())
                .quantity(po.getQuantity()).amount(po.getAmount()).addressId(po.getAddressId())
                .status(po.getStatus()).createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private OrderPO toPO(Order o) {
        OrderPO po = new OrderPO();
        po.setId(o.getId()); po.setRequestId(o.getRequestId()); po.setUserId(o.getUserId());
        po.setOrderType(o.getOrderType()); po.setSpuId(o.getSpuId()); po.setSkuId(o.getSkuId());
        po.setActivityId(o.getActivityId()); po.setTeamId(o.getTeamId()); po.setTeamMemberId(o.getTeamMemberId());
        po.setQuantity(o.getQuantity()); po.setAmount(o.getAmount()); po.setAddressId(o.getAddressId());
        po.setStatus(o.getStatus()); po.setCreateTime(o.getCreateTime()); po.setUpdateTime(o.getUpdateTime());
        return po;
    }
}
