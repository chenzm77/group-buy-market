package com.github.chenzm77.inventory.infrastructure.dao;

import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryItemPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderInventoryItemMapper {

    void insert(OrderInventoryItemPO po);

    List<OrderInventoryItemPO> selectByOrderInventoryId(@Param("orderInventoryId") Long orderInventoryId);

    List<OrderInventoryItemPO> selectByOrderId(@Param("orderId") Long orderId);
}
