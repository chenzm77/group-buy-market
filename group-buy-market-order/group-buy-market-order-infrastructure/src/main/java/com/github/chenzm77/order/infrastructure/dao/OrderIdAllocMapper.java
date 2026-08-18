package com.github.chenzm77.order.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderIdAllocMapper {

    /** INSERT ... ON DUPLICATE KEY UPDATE order_id = LAST_INSERT_ID(order_id)，随后读 LAST_INSERT_ID() */
    int insertAlloc(@Param("allocationKey") String allocationKey, @Param("createTime") Long createTime);

    Long selectLastInsertId();
}
