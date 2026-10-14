package com.github.chenzm77.refund.domain.service;

import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;

public interface RefundDomainService {
    RefundOrder apply(Long orderId, Long userId, String reason);
    /** 用户申请需验证订单归属；系统退款仍使用内部 apply。 */
    RefundOrder applyForUser(Long orderId, Long userId, String reason);
    RefundOrder approve(Long refundId, Long approveUserId);
    RefundOrder reject(Long refundId, String rejectReason);
    RefundOrder shipGoods(Long refundId, String refundNo, String logisticsCompany, String logisticsNo, Long userId);
    RefundOrder execute(Long refundId, String refundNo);
    RefundOrder successByRefundNo(String refundNo);
    RefundOrder failByRefundNo(String refundNo, String failReason);
    RefundOrder get(Long refundId, String refundNo);
    RefundOrder getForUser(Long refundId, String refundNo, Long userId);

    /** 按订单查退款单（系统退款幂等） */
    RefundOrder findByOrderId(Long orderId);
}
