package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.repository.OrderItemRepository;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderItemMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderItemPO;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.Collections;
import java.util.List;

@Repository
public class OrderItemRepositoryImpl implements OrderItemRepository {

    @Resource
    private OrderItemMapper orderItemMapper;

    @Override
    public void saveAll(List<OrderItem> items) {
        if (items.isEmpty()) return;
        long now = Instant.now().getEpochSecond();
        orderItemMapper.insertBatch(items.stream().map(item -> toPO(item, now)).toList());
    }

    private static OrderItemPO toPO(OrderItem item, long now) {
        OrderItemPO po = new OrderItemPO();
        po.setOrderId(item.getOrderId());
        po.setSkuId(item.getSkuId());
        po.setSpuName(item.getSpuName());
        po.setImage(item.getImage());
        po.setSpecDescription(item.getSpecDescription());
        po.setQuantity(item.getQuantity());
        po.setOriginalUnitPrice(item.getOriginalUnitPrice());
        po.setDealUnitPrice(item.getDealUnitPrice());
        po.setOriginalSubtotal(item.getOriginalSubtotal());
        po.setActivityDiscountSubtotal(item.getActivityDiscountSubtotal());
        po.setDealSubtotal(item.getDealSubtotal());
        po.setCreateTime(now);
        po.setUpdateTime(now);
        return po;
    }

    @Override
    public List<OrderItem> findByOrderId(Long orderId) {
        List<OrderItemPO> pos = orderItemMapper.selectByOrderId(orderId);
        if (pos == null || pos.isEmpty()) {
            return Collections.emptyList();
        }
        return pos.stream().map(OrderItemRepositoryImpl::toItem).toList();
    }

    static OrderItem toItem(OrderItemPO po) {
        return OrderItem.builder()
                .orderId(po.getOrderId()).skuId(po.getSkuId()).quantity(po.getQuantity())
                .spuName(po.getSpuName()).image(po.getImage()).specDescription(po.getSpecDescription())
                .originalUnitPrice(po.getOriginalUnitPrice()).dealUnitPrice(po.getDealUnitPrice())
                .originalSubtotal(po.getOriginalSubtotal()).activityDiscountSubtotal(po.getActivityDiscountSubtotal())
                .dealSubtotal(po.getDealSubtotal()).createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build();
    }
}
