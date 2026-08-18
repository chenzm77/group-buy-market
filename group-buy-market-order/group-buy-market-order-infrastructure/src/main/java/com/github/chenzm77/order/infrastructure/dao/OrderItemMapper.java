package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.po.OrderItemPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderItemMapper {

    void insert(OrderItemPO po);

    List<OrderItemPO> selectByOrderId(@Param("orderId") Long orderId);
}
