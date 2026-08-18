package com.github.chenzm77.inventory.infrastructure.dao;

import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderInventoryMapper {

    OrderInventoryPO selectByRequestId(@Param("requestId") String requestId);

    OrderInventoryPO selectByOrderId(@Param("orderId") Long orderId);

    /** TCC Try：orderId 行锁读取 */
    OrderInventoryPO selectByOrderIdForUpdate(@Param("orderId") Long orderId);

    void insert(OrderInventoryPO po);

    /** CAS：expectedStatus → targetStatus，并写入 orderId */
    int updateBindOrder(@Param("id") Long id, @Param("orderId") Long orderId,
                        @Param("expectedStatus") String expectedStatus,
                        @Param("targetStatus") String targetStatus);

    /** CAS：expectedStatus → targetStatus */
    int updateStatusCas(@Param("id") Long id,
                        @Param("expectedStatus") String expectedStatus,
                        @Param("targetStatus") String targetStatus);

    /** CAS（带 version）：expectedStatus → targetStatus，version=version+1 */
    int updateStatusCasVersion(@Param("id") Long id,
                               @Param("expectedStatus") String expectedStatus,
                               @Param("targetStatus") String targetStatus,
                               @Param("expectedVersion") Long expectedVersion);

    /** 查询 LOCK_PROCESSING 且超时的记录 */
    List<OrderInventoryPO> selectLockProcessingTimeout(@Param("timeoutSeconds") long timeoutSeconds,
                                                        @Param("nowSeconds") long nowSeconds);

    /** 对账：长期 RESERVED */
    List<OrderInventoryPO> selectReservedForReconcile(@Param("beforeSeconds") long beforeSeconds,
                                                       @Param("limit") int limit);
}
