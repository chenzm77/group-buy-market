package com.github.chenzm77.refund.app.service;

import com.github.chenzm77.refund.app.integration.inbound.command.CreateSystemRefundCommandMessage;
import com.github.chenzm77.refund.app.integration.outbound.command.RefundPaymentCommand;
import com.github.chenzm77.refund.app.integration.outbound.event.*;
import com.github.chenzm77.refund.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.service.RefundDomainService;
import com.github.chenzm77.refund.types.common.Constants;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefundApplicationService {

    @Resource
    private RefundDomainService refundDomainService;
    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;

    @Transactional
    public RefundOrder applyForRefundOrder(Long orderId, String reason, Long userId) {
        RefundOrder o = refundDomainService.applyForUser(orderId, userId, reason);
        integrationMessagePublisher.publish(Constants.MqTopic.REFUND_EVENT, Constants.MqTag.REFUND_APPLIED,
                new RefundAppliedEvent(o.getId(), o.getRefundNo(), o.getOrderId(), o.getUserId()),
                    String.valueOf(o.getOrderId()), "RefundApplied:" + o.getRefundNo(), String.valueOf(o.getOrderId()));
        return o;
    }

    @Transactional
    public void approveRefund(Long refundId, Long approveUserId) {
        RefundOrder o = refundDomainService.approve(refundId, approveUserId);
        integrationMessagePublisher.publish(Constants.MqTopic.REFUND_EVENT, Constants.MqTag.REFUND_APPROVED,
                new RefundApprovedEvent(o.getId(), o.getRefundNo(), o.getOrderId(), o.getUserId(), o.getApproveUserId()),
                    String.valueOf(o.getOrderId()), "RefundApproved:" + o.getRefundNo(), String.valueOf(o.getOrderId()));
    }

    @Transactional
    public void rejectRefund(Long refundId, String rejectReason) {
        RefundOrder o = refundDomainService.reject(refundId, rejectReason);
        integrationMessagePublisher.publish(Constants.MqTopic.REFUND_EVENT, Constants.MqTag.REFUND_REJECTED,
                new RefundRejectedEvent(o.getId(), o.getRefundNo(), o.getOrderId(), o.getUserId(), o.getRejectReason()),
                    String.valueOf(o.getOrderId()), "RefundRejected:" + o.getRefundNo(), String.valueOf(o.getOrderId()));
    }

    @Transactional
    public void shipRefundGoods(Long refundId, String refundNo, String returnLogisticsCompany, String returnLogisticsNo, Long userId) {
        refundDomainService.shipGoods(refundId, refundNo,
                returnLogisticsCompany, returnLogisticsNo, userId);
    }

    @Transactional
    public void executeRefund(Long refundId) {
        RefundOrder o = refundDomainService.execute(refundId, null);
        // 发送 RefundPaymentCommand 给 payment 服务（payment.command.topic:RefundPayment）
        integrationMessagePublisher.publish(Constants.MqTopic.PAYMENT_COMMAND, Constants.MqTag.REFUND_PAYMENT,
                new RefundPaymentCommand(
                        o.getRefundNo(), o.getOrderId(), o.getReason()),
                    String.valueOf(o.getOrderId()), "RefundPayment:" + o.getRefundNo(), String.valueOf(o.getOrderId()));
    }

    /** 消费 PaymentRefunded：REFUNDING → SUCCESS，发布 RefundSucceeded */
    @Transactional
    public void handlePaymentRefunded(String refundNo) {
        RefundOrder o = refundDomainService.successByRefundNo(refundNo);
        integrationMessagePublisher.publish(Constants.MqTopic.REFUND_EVENT, Constants.MqTag.REFUND_SUCCEEDED,
                new RefundSucceededEvent(o.getId(), o.getRefundNo(), o.getOrderId(), o.getUserId()),
                    String.valueOf(o.getOrderId()), "RefundSucceeded:" + o.getRefundNo(), String.valueOf(o.getOrderId()));
    }

    /** 系统退款（拼团失败等）：创建退款单并自动审批，随后触发资金退款 */
    @Transactional
    public void handleCreateSystemRefund(CreateSystemRefundCommandMessage msg) {
        if (msg == null || msg.getOrderId() == null) {
            return;
        }
        // 幂等：同一订单已有退款单则 no-op
        RefundOrder existing = refundDomainService.findByOrderId(msg.getOrderId());
        if (existing != null) {
            return;
        }
        RefundOrder o = refundDomainService.apply(msg.getOrderId(), msg.getUserId(), msg.getReason());
        RefundOrder approved = refundDomainService.approve(o.getId(), Constants.SYSTEM_USER_ID);
        integrationMessagePublisher.publish(Constants.MqTopic.PAYMENT_COMMAND, Constants.MqTag.REFUND_PAYMENT,
                new RefundPaymentCommand(
                        approved.getRefundNo(), approved.getOrderId(), approved.getReason()),
                    String.valueOf(approved.getOrderId()), "RefundPayment:" + approved.getRefundNo(), String.valueOf(approved.getOrderId()));
    }

    public RefundOrder queryRefund(Long refundId, String refundNo, Long userId) {
        RefundOrder o = refundDomainService.getForUser(refundId, refundNo, userId);
        return o;
    }
}
