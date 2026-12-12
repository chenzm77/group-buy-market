package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;
import com.alibaba.fastjson.JSON;
import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderItemMapper;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderItemPO;
import com.github.chenzm77.order.infrastructure.dao.po.OrderPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderRepositoryImpl implements OrderRepository {

    @Resource
    private OrderMapper orderMapper;

    @Resource
    private OrderItemMapper orderItemMapper;

    @Override
    public Order findByRequestId(String requestId) {
        return toEntity(orderMapper.selectByRequestId(requestId));
    }

    @Override
    public Order findById(Long orderId) {
        return toEntity(orderMapper.selectById(orderId));
    }

    @Override
    public Order findByIdForUpdate(Long orderId) {
        return toEntity(orderMapper.selectByIdForUpdate(orderId));
    }

    @Override
    public Order findByOrderNo(String orderNo) {
        return toEntity(orderMapper.selectByOrderNo(orderNo));
    }

    @Override
    public void save(Order order) {
        if (order.getId() == null) {
            throw new IllegalArgumentException("新订单必须使用创建流程预分配的 orderId");
        }
        OrderPO po = toPO(order);
        orderMapper.insert(po);
    }

    @Override
    public void saveSystemRefund(Order order) {
        OrderPO refund = new OrderPO();
        refund.setId(order.getId());
        refund.setSystemRefundStatus(order.getSystemRefundStatus());
        refund.setSystemRefundNo(order.getSystemRefundNo());
        refund.setSystemRefundVersion(order.getSystemRefundVersion());
        refund.setSystemRefundReason(order.getSystemRefundReason());
        if (orderMapper.updateSystemRefund(refund) != 1) {
            throw new IllegalStateException("保存系统退款失败 orderId=" + order.getId());
        }
    }

    @Override
    public List<Long> findExpiredUnpaid(long now, long afterOrderId, int limit) {
        return orderMapper.selectExpiredUnpaid(now, afterOrderId, limit);
    }

    @Override
    public List<Order> findFailedSystemRefunds(long afterOrderId, int limit) {
        return orderMapper.selectFailedSystemRefunds(afterOrderId, limit).stream()
                .map(this::toOrder).toList();
    }

    @Override
    public int updateAfterSales(Long orderId, long refundVersion, String status) {
        return orderMapper.updateAfterSales(orderId, refundVersion, status);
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
        Order order = toOrder(po);
        order.setItems(loadItems(po.getId()));
        return order;
    }

    private Order toOrder(OrderPO po) {
        return Order.builder()
                .id(po.getId()).orderNo(po.getOrderNo()).requestId(po.getRequestId()).userId(po.getUserId())
                .orderType(po.getOrderType()).spuId(po.getSpuId()).skuId(po.getSkuId())
                .activityId(po.getActivityId()).teamId(po.getTeamId()).teamMemberId(po.getTeamMemberId())
                .quantity(po.getQuantity()).amount(po.getAmount())
                .originalAmount(po.getOriginalAmount()).activityDiscountAmount(po.getActivityDiscountAmount())
                .couponDiscountAmount(po.getCouponDiscountAmount()).payableAmount(po.getPayableAmount())
                .priceRuleVersion(po.getPriceRuleVersion()).priceSnapshotJson(po.getPriceSnapshotJson())
                .version(po.getVersion()).addressId(po.getAddressId())
                .shippingAddress(JSON.parseObject(po.getAddressSnapshotJson(), ShippingAddress.class))
                .afterSalesStatus(po.getAfterSalesStatus()).refundVersion(po.getRefundVersion()).userCouponId(po.getUserCouponId())
                .systemRefundStatus(po.getSystemRefundStatus()).systemRefundNo(po.getSystemRefundNo())
                .systemRefundVersion(po.getSystemRefundVersion()).systemRefundReason(po.getSystemRefundReason())
                .paymentDeadlineAt(po.getPaymentDeadlineAt()).status(po.getStatus()).createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private List<OrderItem> loadItems(Long orderId) {
        List<OrderItemPO> items = orderItemMapper.selectByOrderId(orderId);
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }
        return items.stream().map(OrderItemRepositoryImpl::toItem).toList();
    }

    @Override
    public List<Order> findUserOrders(Long userId, String filter, Long beforeTime, Long beforeId, int limit) {
        List<Order> page = orderMapper.selectUserOrders(userId, filter, beforeTime, beforeId, limit)
                .stream().map(this::toOrder).toList();
        if (page.isEmpty()) return page;

        var ids = page.stream().map(Order::getId).toList();
        var items = orderItemMapper.selectByOrderIds(ids).stream().map(OrderItemRepositoryImpl::toItem)
                .collect(Collectors.groupingBy(OrderItem::getOrderId));
        page.forEach(order -> order.setItems(items.getOrDefault(order.getId(), List.of())));
        return page;
    }

    private OrderPO toPO(Order order) {
        OrderPO po = new OrderPO();
        po.setId(order.getId());
        po.setOrderNo(order.getOrderNo());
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
        po.setAddressSnapshotJson(JSON.toJSONString(order.getShippingAddress()));
        po.setAfterSalesStatus(order.getAfterSalesStatus() == null ? "NONE" : order.getAfterSalesStatus());
        po.setRefundVersion(order.getRefundVersion());
        po.setUserCouponId(order.getUserCouponId());
        po.setPaymentDeadlineAt(order.getPaymentDeadlineAt());
        po.setStatus(order.getStatus());
        po.setCreateTime(order.getCreateTime());
        po.setUpdateTime(order.getUpdateTime());
        return po;
    }
}
