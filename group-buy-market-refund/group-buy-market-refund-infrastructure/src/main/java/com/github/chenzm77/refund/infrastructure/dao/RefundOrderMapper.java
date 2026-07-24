package com.github.chenzm77.refund.infrastructure.dao;

import com.github.chenzm77.refund.infrastructure.dao.po.RefundOrderPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefundOrderMapper {
    RefundOrderPO selectById(@Param("id") Long id);
    RefundOrderPO selectByRefundNo(@Param("refundNo") String refundNo);
    RefundOrderPO selectByOrderId(@Param("orderId") Long orderId);
    void insert(RefundOrderPO po);
    void update(RefundOrderPO po);
}
