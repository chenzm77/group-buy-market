package com.github.chenzm77.order.infrastructure.dao.mapper;

import org.apache.ibatis.annotations.Param;

public interface OrderIdAllocMapper {

    /** INSERT ... ON DUPLICATE KEY UPDATE order_id = LAST_INSERT_ID(order_id)，随后读 LAST_INSERT_ID() */
    int insertAlloc(@Param("allocationKey") String allocationKey, @Param("createTime") Long createTime);

    Long selectLastInsertId();
}
