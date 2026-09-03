package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryItemRepository;
import com.github.chenzm77.inventory.infrastructure.dao.mapper.OrderInventoryItemMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryItemPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderInventoryItemRepositoryImpl implements OrderInventoryItemRepository {

    @Resource
    private OrderInventoryItemMapper mapper;

    @Override
    public void save(OrderInventoryItem item) {
        long now = Instant.now().getEpochSecond();
        OrderInventoryItemPO po = new OrderInventoryItemPO();
        po.setOrderInventoryId(item.getOrderInventoryId());
        po.setSkuId(item.getSkuId());
        po.setQuantity(item.getQuantity());
        po.setCreateTime(now);
        po.setUpdateTime(now);
        mapper.insert(po);
        item.setId(po.getId());
    }

    @Override
    public List<OrderInventoryItem> findByOrderInventoryId(Long orderInventoryId) {
        List<OrderInventoryItemPO> pos = mapper.selectByOrderInventoryId(orderInventoryId);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public List<OrderInventoryItem> findByOrderId(Long orderId) {
        List<OrderInventoryItemPO> pos = mapper.selectByOrderId(orderId);
        if (pos == null || pos.isEmpty()) return Collections.emptyList();
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private OrderInventoryItem toEntity(OrderInventoryItemPO po) {
        return OrderInventoryItem.builder()
                .id(po.getId()).orderInventoryId(po.getOrderInventoryId())
                .skuId(po.getSkuId()).quantity(po.getQuantity())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }
}
