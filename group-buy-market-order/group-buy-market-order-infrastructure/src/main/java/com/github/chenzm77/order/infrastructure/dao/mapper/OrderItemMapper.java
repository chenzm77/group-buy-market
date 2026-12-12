package com.github.chenzm77.order.infrastructure.dao.mapper;

import com.github.chenzm77.order.infrastructure.dao.po.OrderItemPO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface OrderItemMapper {

    void insert(OrderItemPO po);

    List<OrderItemPO> selectByOrderId(@Param("orderId") Long orderId);

    List<OrderItemPO> selectByOrderIds(@Param("orderIds") List<Long> orderIds);
}
