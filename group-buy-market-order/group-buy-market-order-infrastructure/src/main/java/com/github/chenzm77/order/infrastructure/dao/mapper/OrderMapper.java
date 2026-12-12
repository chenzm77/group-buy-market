package com.github.chenzm77.order.infrastructure.dao.mapper;

import com.github.chenzm77.order.infrastructure.dao.po.OrderPO;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

public interface OrderMapper {
    int updateSystemRefund(OrderPO order);

    List<Long> selectExpiredUnpaid(@Param("now") long now, @Param("afterOrderId") long afterOrderId,
                                   @Param("limit") int limit);

    List<OrderPO> selectFailedSystemRefunds(@Param("afterOrderId") long afterOrderId, @Param("limit") int limit);

    int updateAfterSales(@Param("id") Long id, @Param("refundVersion") long refundVersion,
                         @Param("afterSalesStatus") String afterSalesStatus);


    OrderPO selectById(Long id);
    OrderPO selectByIdForUpdate(Long id);

    OrderPO selectByRequestId(String requestId);

    OrderPO selectByOrderNo(String orderNo);

    void insert(OrderPO po);

    int casUpdateStatus(@Param("id") Long id,
                        @Param("fromStatus") String fromStatus,
                        @Param("toStatus") String toStatus);

    int casUpdateStatusIn(@Param("id") Long id,
                          @Param("fromStatuses") Collection<String> fromStatuses,
                          @Param("toStatus") String toStatus);

    List<OrderPO> selectUserOrders(@Param("userId") Long userId, @Param("filter") String filter,
                                   @Param("beforeTime") Long beforeTime, @Param("beforeId") Long beforeId,
                                   @Param("limit") int limit);
}
