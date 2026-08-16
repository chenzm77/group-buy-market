package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.po.OrderPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;

@Mapper
public interface OrderMapper {

    OrderPO selectById(Long id);

    OrderPO selectByRequestId(String requestId);

    void insert(OrderPO po);

    int casUpdateStatus(@Param("id") Long id,
                        @Param("fromStatus") String fromStatus,
                        @Param("toStatus") String toStatus);

    int casUpdateStatusIn(@Param("id") Long id,
                          @Param("fromStatuses") Collection<String> fromStatuses,
                          @Param("toStatus") String toStatus);
}