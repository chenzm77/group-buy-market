package com.github.chenzm77.inventory.infrastructure.dao;

import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderInventoryMapper {

    OrderInventoryPO selectByOrderId(@Param("orderId") Long orderId);

    /** TCC Try：orderId 行锁读取 */
    OrderInventoryPO selectByOrderIdForUpdate(@Param("orderId") Long orderId);

    void insert(OrderInventoryPO po);

    /** CAS（带 version）：expectedStatus → targetStatus，version=version+1 */
    int updateStatusCasVersion(@Param("id") Long id,
                               @Param("expectedStatus") String expectedStatus,
                               @Param("targetStatus") String targetStatus,
                               @Param("expectedVersion") Long expectedVersion);

    /** 对账：长期 RESERVED */
    List<OrderInventoryPO> selectReservedForReconcile(@Param("beforeSeconds") long beforeSeconds,
                                                       @Param("limit") int limit);
}
