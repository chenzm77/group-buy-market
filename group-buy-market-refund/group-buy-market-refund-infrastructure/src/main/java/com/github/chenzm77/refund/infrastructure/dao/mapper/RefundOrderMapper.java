package com.github.chenzm77.refund.infrastructure.dao.mapper;

import com.github.chenzm77.refund.infrastructure.dao.po.RefundOrderPO;
import org.apache.ibatis.annotations.Param;

public interface RefundOrderMapper {
    RefundOrderPO selectById(@Param("id") Long id);
    RefundOrderPO selectByRefundNo(@Param("refundNo") String refundNo);
    RefundOrderPO lockByRefundNo(@Param("refundNo") String refundNo);
    RefundOrderPO selectByOrderId(@Param("orderId") Long orderId);
    RefundOrderPO lockById(@Param("id") Long id);
    RefundOrderPO lockByOrderId(@Param("orderId") Long orderId);
    java.util.List<RefundOrderPO> list(@Param("status") String status, @Param("limit") int limit, @Param("offset") long offset);
    long countStalledProcessing(@Param("updatedBefore") long updatedBefore);
    void insert(RefundOrderPO po);
    void update(RefundOrderPO po);
}
