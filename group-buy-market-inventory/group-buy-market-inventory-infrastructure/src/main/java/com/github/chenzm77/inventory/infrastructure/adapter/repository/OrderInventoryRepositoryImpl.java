package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.infrastructure.dao.OrderInventoryMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderInventoryRepositoryImpl implements OrderInventoryRepository {

    @Resource
    private OrderInventoryMapper orderInventoryMapper;

    @Override
    public OrderInventory findByRequestId(String requestId) {
        OrderInventoryPO po = orderInventoryMapper.selectByRequestId(requestId);
        return po == null ? null : toEntity(po);
    }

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
        orderInventory.setId(po.getId());
    }

    @Override
    public int bindOrderCas(Long id, Long orderId, String expectedStatus, String targetStatus) {
        return orderInventoryMapper.updateBindOrder(id, orderId, expectedStatus, targetStatus);
    }

    @Override
    public int updateStatusCas(Long id, String expectedStatus, String targetStatus) {
        return orderInventoryMapper.updateStatusCas(id, expectedStatus, targetStatus);
    }

    @Override
    public int updateStatusCasVersion(Long id, String expectedStatus, String targetStatus, Long expectedVersion) {
        return orderInventoryMapper.updateStatusCasVersion(id, expectedStatus, targetStatus, expectedVersion);
    }

    @Override
    public List<OrderInventory> findLockProcessingTimeout(long timeoutSeconds) {
        long nowSeconds = Instant.now().getEpochSecond();
        List<OrderInventoryPO> pos = orderInventoryMapper.selectLockProcessingTimeout(timeoutSeconds, nowSeconds);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public List<OrderInventory> findReservedForReconcile(long beforeSeconds, int limit) {
        List<OrderInventoryPO> pos = orderInventoryMapper.selectReservedForReconcile(beforeSeconds, limit);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private OrderInventory toEntity(OrderInventoryPO po) {
        return OrderInventory.builder()
                .id(po.getId()).requestId(po.getRequestId()).orderId(po.getOrderId())
                .spuId(po.getSpuId()).skuId(po.getSkuId()).activityId(po.getActivityId())
                .quantity(po.getQuantity()).resourceFingerprint(po.getResourceFingerprint())
                .status(po.getStatus()).cancelReason(po.getCancelReason()).refundId(po.getRefundId())
                .version(po.getVersion())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private OrderInventoryPO toPO(OrderInventory entity) {
        OrderInventoryPO po = new OrderInventoryPO();
        po.setId(entity.getId());
        po.setRequestId(entity.getRequestId());
        po.setOrderId(entity.getOrderId());
        po.setSpuId(entity.getSpuId());
        po.setSkuId(entity.getSkuId());
        po.setActivityId(entity.getActivityId());
        po.setQuantity(entity.getQuantity());
        po.setResourceFingerprint(entity.getResourceFingerprint());
        po.setStatus(entity.getStatus());
        po.setCancelReason(entity.getCancelReason());
        po.setRefundId(entity.getRefundId());
        po.setVersion(entity.getVersion());
        po.setCreateTime(entity.getCreateTime());
        po.setUpdateTime(entity.getUpdateTime());
        return po;
    }
}
