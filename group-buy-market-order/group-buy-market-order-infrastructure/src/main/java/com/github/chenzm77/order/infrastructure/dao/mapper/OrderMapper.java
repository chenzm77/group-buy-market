package com.github.chenzm77.order.infrastructure.dao.mapper;

import com.github.chenzm77.order.infrastructure.dao.po.OrderPO;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;

public interface OrderMapper {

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
}
