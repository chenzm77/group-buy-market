package com.github.chenzm77.order.infrastructure.dao.mapper;

import com.github.chenzm77.order.infrastructure.dao.po.OrderCreationProcessPO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface OrderCreationProcessMapper {

    OrderCreationProcessPO selectByRequestId(@Param("requestId") String requestId);

    OrderCreationProcessPO selectByRequestIdForUpdate(@Param("requestId") String requestId);

    OrderCreationProcessPO selectByOrderId(@Param("orderId") Long orderId);

    int insert(OrderCreationProcessPO po);

    int update(OrderCreationProcessPO po);

    int tryAcquireExpiredLease(@Param("orderId") Long orderId, @Param("newOwner") String newOwner,
                               @Param("newLeaseUntil") Long newLeaseUntil, @Param("nowSeconds") Long nowSeconds);

    int renewLease(@Param("orderId") Long orderId, @Param("owner") String owner,
                   @Param("newLeaseUntil") Long newLeaseUntil, @Param("nowSeconds") Long nowSeconds);

    int markProgress(@Param("orderId") Long orderId, @Param("owner") String owner,
                     @Param("nowSeconds") Long nowSeconds, @Param("technicalError") String technicalError);

    int casToCommitted(@Param("orderId") Long orderId, @Param("owner") String owner, @Param("nowSeconds") Long nowSeconds);

    int casToAbortedByOwner(@Param("orderId") Long orderId, @Param("owner") String owner,
                            @Param("code") String code, @Param("reason") String reason, @Param("nowSeconds") Long nowSeconds);

    int casToAbortedByRecovery(@Param("orderId") Long orderId, @Param("code") String code,
                               @Param("reason") String reason, @Param("nowSeconds") Long nowSeconds);

    List<OrderCreationProcessPO> selectRecoverable(@Param("nowSeconds") Long nowSeconds,
                                                    @Param("afterOrderId") long afterOrderId, @Param("limit") int limit);
}
