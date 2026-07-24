package com.github.chenzm77.refund.domain.service;

import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;

public interface RefundDomainService {
    RefundOrder apply(Long orderId, Long userId, String reason);
    RefundOrder approve(Long refundId, Long approveUserId);
    RefundOrder reject(Long refundId, String rejectReason);
    RefundOrder execute(Long refundId);
    RefundOrder success(Long refundId);
    RefundOrder get(Long refundId, String refundNo);
}
