package com.github.chenzm77.fulfillment.infrastructure.dao;

import com.github.chenzm77.fulfillment.infrastructure.dao.po.FulfillmentOrderPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FulfillmentOrderMapper {
    FulfillmentOrderPO selectByOrderId(@Param("orderId") Long orderId);
    void insert(FulfillmentOrderPO po);
    void update(FulfillmentOrderPO po);
}
