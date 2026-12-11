package com.github.chenzm77.refund.domain.refund.repository;

import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;

public interface RefundOrderRepository {
    RefundOrder findById(Long id);
    RefundOrder findByRefundNo(String refundNo);
    RefundOrder lockByRefundNo(String refundNo);
    RefundOrder findByOrderId(Long orderId);
    RefundOrder lockById(Long id);
    RefundOrder lockByOrderId(Long orderId);
    java.util.List<RefundOrder> list(String status, int limit, long offset);

    long countStalledProcessing(long updatedBefore);

    void saveIfAbsent(RefundOrder refundOrder);
    void update(RefundOrder refundOrder);
}
