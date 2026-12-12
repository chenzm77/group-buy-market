package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.infrastructure.dao.mapper.OrderInventoryMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderInventoryRepositoryImpl implements OrderInventoryRepository {

    @Resource
    private OrderInventoryMapper orderInventoryMapper;

    @Override
    public OrderInventory findByOrderId(Long orderId) {
        if (orderId == null) return null;
        OrderInventoryPO po = orderInventoryMapper.selectByOrderId(orderId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public OrderInventory findByOrderIdForUpdate(Long orderId) {
        if (orderId == null) return null;
        OrderInventoryPO po = orderInventoryMapper.selectByOrderIdForUpdate(orderId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(OrderInventory orderInventory) {
        OrderInventoryPO po = toPO(orderInventory);
        orderInventoryMapper.insert(po);
    }

    @Override
    public int updateStatus(OrderInventory reservation, String expectedStatus) {
        return orderInventoryMapper.updateStatus(toPO(reservation), expectedStatus);
    }

    @Override
    public List<OrderInventory> findReservedForReconcile(long beforeSeconds, Long afterCreateTime, Long afterOrderId, int limit) {
        List<OrderInventoryPO> pos = orderInventoryMapper.selectReservedForReconcile(beforeSeconds, afterCreateTime, afterOrderId, limit);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private OrderInventory toEntity(OrderInventoryPO po) {
        return OrderInventory.builder()
                .orderId(po.getOrderId()).spuId(po.getSpuId()).activityId(po.getActivityId())
                .resourceFingerprint(po.getResourceFingerprint())
                .status(po.getStatus()).cancelReason(po.getCancelReason()).refundNo(po.getRefundNo())
                .version(po.getVersion())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private OrderInventoryPO toPO(OrderInventory entity) {
        OrderInventoryPO po = new OrderInventoryPO();
        po.setOrderId(entity.getOrderId());
        po.setSpuId(entity.getSpuId());
        po.setActivityId(entity.getActivityId());
        po.setResourceFingerprint(entity.getResourceFingerprint());
        po.setStatus(entity.getStatus());
        po.setCancelReason(entity.getCancelReason());
        po.setRefundNo(entity.getRefundNo());
        po.setVersion(entity.getVersion());
        po.setCreateTime(entity.getCreateTime());
        po.setUpdateTime(entity.getUpdateTime());
        return po;
    }
}
