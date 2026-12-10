package com.github.chenzm77.inventory.infrastructure.dao.mapper;

import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryPO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface OrderInventoryMapper {

    OrderInventoryPO selectByOrderId(@Param("orderId") Long orderId);

    /** TCC Try：orderId 行锁读取 */
    OrderInventoryPO selectByOrderIdForUpdate(@Param("orderId") Long orderId);

    void insert(OrderInventoryPO po);

    /** CAS（带 version）：expectedStatus → targetStatus，version=version+1 */
    int updateStatus(@Param("reservation") OrderInventoryPO reservation, @Param("expectedStatus") String expectedStatus);

    /** 对账：长期 RESERVED */
    List<OrderInventoryPO> selectReservedForReconcile(@Param("beforeSeconds") long beforeSeconds,
                                                       @Param("afterCreateTime") Long afterCreateTime,
                                                       @Param("afterOrderId") Long afterOrderId,
                                                       @Param("limit") int limit);
}
