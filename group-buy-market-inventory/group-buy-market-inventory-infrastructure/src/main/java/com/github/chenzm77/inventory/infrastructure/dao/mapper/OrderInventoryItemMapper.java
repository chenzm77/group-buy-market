package com.github.chenzm77.inventory.infrastructure.dao.mapper;

import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryItemPO;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface OrderInventoryItemMapper {

    void insertAll(@Param("items") List<OrderInventoryItem> items, @Param("now") long now);

    List<OrderInventoryItemPO> selectByOrderInventoryId(@Param("orderInventoryId") Long orderInventoryId);

    List<OrderInventoryItemPO> selectByOrderId(@Param("orderId") Long orderId);
}
