package com.github.chenzm77.fulfillment.infrastructure.dao.mapper;

import com.github.chenzm77.fulfillment.infrastructure.dao.po.FulfillmentOrderPO;
import org.apache.ibatis.annotations.Param;

public interface FulfillmentOrderMapper {
    FulfillmentOrderPO selectByOrderId(@Param("orderId") Long orderId);
    FulfillmentOrderPO lockByOrderId(@Param("orderId") Long orderId);
    java.util.List<FulfillmentOrderPO> list(@Param("status") String status, @Param("limit") int limit, @Param("offset") long offset);
    void insert(FulfillmentOrderPO po);
    void update(FulfillmentOrderPO po);
}
