package com.github.chenzm77.refund.domain.refund.repository;

import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;

public interface RefundOrderRepository {
    RefundOrder findById(Long id);
    RefundOrder findByRefundNo(String refundNo);
    RefundOrder findByOrderId(Long orderId);
    void save(RefundOrder refundOrder);
    void update(RefundOrder refundOrder);
}
