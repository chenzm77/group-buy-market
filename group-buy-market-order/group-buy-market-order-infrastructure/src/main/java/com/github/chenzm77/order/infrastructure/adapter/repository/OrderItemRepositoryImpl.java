package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.domain.order.model.entity.OrderItem;
import com.github.chenzm77.order.domain.order.repository.OrderItemRepository;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderItemMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderItemPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderItemRepositoryImpl implements OrderItemRepository {

    @Resource
    private OrderItemMapper orderItemMapper;

    @Override
    public void save(OrderItem item) {
        long now = Instant.now().getEpochSecond();
        OrderItemPO po = new OrderItemPO();
        po.setOrderId(item.getOrderId());
        po.setSkuId(item.getSkuId());
        po.setQuantity(item.getQuantity());
        po.setOriginalUnitPrice(item.getOriginalUnitPrice());
        po.setDealUnitPrice(item.getDealUnitPrice());
        po.setOriginalSubtotal(item.getOriginalSubtotal());
        po.setActivityDiscountSubtotal(item.getActivityDiscountSubtotal());
        po.setDealSubtotal(item.getDealSubtotal());
        po.setCreateTime(now);
        po.setUpdateTime(now);
        orderItemMapper.insert(po);
        item.setId(po.getId());
    }

    @Override
    public List<OrderItem> findByOrderId(Long orderId) {
        List<OrderItemPO> pos = orderItemMapper.selectByOrderId(orderId);
        if (pos == null || pos.isEmpty()) {
            return Collections.emptyList();
        }
        return pos.stream().map(po -> OrderItem.builder()
                .id(po.getId()).orderId(po.getOrderId()).skuId(po.getSkuId()).quantity(po.getQuantity())
                .originalUnitPrice(po.getOriginalUnitPrice()).dealUnitPrice(po.getDealUnitPrice())
                .originalSubtotal(po.getOriginalSubtotal()).activityDiscountSubtotal(po.getActivityDiscountSubtotal())
                .dealSubtotal(po.getDealSubtotal()).createTime(po.getCreateTime()).updateTime(po.getUpdateTime())
                .build()).collect(Collectors.toList());
    }
}
