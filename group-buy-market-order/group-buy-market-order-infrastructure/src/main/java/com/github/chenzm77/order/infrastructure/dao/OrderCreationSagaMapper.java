package com.github.chenzm77.order.infrastructure.dao;

import com.github.chenzm77.order.infrastructure.dao.po.OrderCreationSagaPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderCreationSagaMapper {

    OrderCreationSagaPO selectByRequestId(@Param("requestId") String requestId);

    OrderCreationSagaPO selectByRequestIdForUpdate(@Param("requestId") String requestId);

    void insert(OrderCreationSagaPO po);

    int updateSaga(OrderCreationSagaPO po);

    List<OrderCreationSagaPO> selectCompensating();
}
