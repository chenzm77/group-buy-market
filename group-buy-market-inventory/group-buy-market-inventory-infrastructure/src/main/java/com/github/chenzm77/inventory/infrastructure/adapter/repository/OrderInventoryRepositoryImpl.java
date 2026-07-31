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
    public void save(OrderInventory orderInventory) {
        orderInventoryMapper.insert(toPO(orderInventory));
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
    public List<OrderInventory> findLockProcessingTimeout(long timeoutSeconds) {
        long nowSeconds = Instant.now().getEpochSecond();
        List<OrderInventoryPO> pos = orderInventoryMapper.selectLockProcessingTimeout(timeoutSeconds, nowSeconds);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private OrderInventory toEntity(OrderInventoryPO po) {
        return OrderInventory.builder()
                .id(po.getId()).requestId(po.getRequestId()).orderId(po.getOrderId())
                .skuId(po.getSkuId()).activityId(po.getActivityId()).quantity(po.getQuantity())
                .status(po.getStatus()).createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }

    private OrderInventoryPO toPO(OrderInventory entity) {
        OrderInventoryPO po = new OrderInventoryPO();
        po.setId(entity.getId());
        po.setRequestId(entity.getRequestId());
        po.setOrderId(entity.getOrderId());
        po.setSkuId(entity.getSkuId());
        po.setActivityId(entity.getActivityId());
        po.setQuantity(entity.getQuantity());
        po.setStatus(entity.getStatus());
        po.setCreateTime(entity.getCreateTime());
        po.setUpdateTime(entity.getUpdateTime());
        return po;
    }
}
