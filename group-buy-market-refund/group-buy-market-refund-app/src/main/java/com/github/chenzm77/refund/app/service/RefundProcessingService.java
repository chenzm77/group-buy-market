package com.github.chenzm77.refund.app.service;

import com.github.chenzm77.refund.app.acl.OrderProvider.OrderSnapshot;
import com.github.chenzm77.refund.app.integration.inbound.command.CreateSystemRefundCommandMessage;
import com.github.chenzm77.refund.app.integration.inbound.event.*;
import com.github.chenzm77.refund.app.integration.outbound.command.CancelFulfillmentCommand;
import com.github.chenzm77.refund.app.integration.outbound.command.RefundPaymentCommand;
import com.github.chenzm77.refund.app.integration.outbound.event.RefundProgressEvent;
import com.github.chenzm77.refund.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.refund.model.valueobject.RefundType;
import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.github.chenzm77.refund.domain.refund.model.valueobject.RefundType.*;

import static com.github.chenzm77.refund.types.common.Constants.MqTag.*;
import static com.github.chenzm77.refund.types.common.Constants.MqTopic.*;

@Service
@RequiredArgsConstructor
public class RefundProcessingService {
    private final RefundOrderRepository refunds;
    private final IntegrationMessagePublisher publisher;

    @Transactional
    public RefundOrder openApplication(OrderSnapshot order, String reason, RefundType type) {
        RefundOrder candidate = RefundOrder.create(order.orderId(), order.userId(), order.payableAmount(), reason, type);
        RefundOrder current = storeOrLoad(candidate);
        if (candidate.getRefundNo().equals(current.getRefundNo())) {
            publishProgress(REFUND_APPLIED, current, null);
            if (type == BEFORE_SHIPMENT_REFUND) {
                publish(FULFILLMENT_COMMAND, CANCEL_FULFILLMENT, current, new CancelFulfillmentCommand(
                        current.getOrderId(), current.getUserId(), current.getRefundNo(), current.getVersion()));
            }
        } else if (type == RETURN_AND_REFUND && current.requestReturn(reason)) {
            refunds.update(current);
            publishProgress(REFUND_APPLIED, current, null);
        }
        return current;
    }

    @Transactional
    public void handleCreateSystemRefund(CreateSystemRefundCommandMessage message) {
        RefundOrder candidate = RefundOrder.create(message.getOrderId(), message.getUserId(),
                message.getRefundAmount(), message.getReason(), SYSTEM_REFUND);
        RefundOrder current = storeOrLoad(candidate);
        if (candidate.getRefundNo().equals(current.getRefundNo())) {
            publishPaymentRequest(current);
        } else if (current.getRefundType() != SYSTEM_REFUND) {
            throw new IllegalStateException("系统退款与已有售后冲突 orderId=" + current.getOrderId());
        }
    }

    @Transactional
    public void handleCancellationResult(FulfillmentCancellationResultMessage event, boolean canceled) {
        RefundOrder refund = lock(event.getRefundNo());
        if (!refund.getOrderId().equals(event.getOrderId())) throw new IllegalArgumentException("履约取消结果的订单不匹配");
        if (!refund.recordCancellation(event.getRefundVersion(), canceled)) return;
        refunds.update(refund);
        if (canceled) {
            publishPaymentRequest(refund);
        } else {
            publishProgress(REFUND_REJECTED, refund, refund.getRejectReason());
        }
    }

    @Transactional
    public void handlePaymentRefunded(PaymentRefundedEventMessage event) {
        RefundOrder refund = lock(event.getRefundNo());
        if (!refund.complete(event.getOrderId(), event.getRefundAmount(), event.getRefundedAt())) return;
        refunds.update(refund);
        publishProgress(REFUND_SUCCEEDED, refund, null);
    }

    @Transactional
    public void handlePaymentRefundFailed(PaymentRefundFailedEventMessage event) {
        RefundOrder refund = lock(event.getRefundNo());
        if (!refund.fail(event.getOrderId(), event.getRefundAmount(), event.getRefundVersion(), event.getFailureCode())) return;
        refunds.update(refund);
        publishProgress(REFUND_FAILED, refund, refund.getFailReason());
    }

    // 调用方的事务负责退款状态和 Outbox 原子提交。
    void publishPaymentRequest(RefundOrder refund) {
        publishProgress(REFUND_PROCESSING, refund, null);
        publish(PAYMENT_COMMAND, REFUND_PAYMENT, refund, new RefundPaymentCommand(
                refund.getRefundNo(), refund.getOrderId(), refund.getRefundAmount(),
                refund.getReason() == null || refund.getReason().isBlank() ? "USER_REQUEST" : refund.getReason(),
                refund.getVersion(), System.currentTimeMillis()));
    }

    void publishProgress(String tag, RefundOrder refund, String reason) {
        publish(REFUND_EVENT, tag, refund, new RefundProgressEvent(
                refund.getId(), refund.getRefundNo(), refund.getOrderId(), refund.getUserId(), refund.getRefundAmount(),
                refund.getRefundType().name(), refund.getVersion(), refund.getRestock(), reason, System.currentTimeMillis()));
    }

    private void publish(String topic, String tag, RefundOrder refund, Object payload) {
        String key = refund.getOrderId().toString();
        publisher.publish(topic, tag, payload, key, tag + ":" + refund.getRefundNo() + ":" + refund.getVersion(), key);
    }

    private RefundOrder lock(String refundNo) {
        RefundOrder refund = refunds.lockByRefundNo(refundNo);
        if (refund == null) throw new IllegalStateException("退款单不存在 refundNo=" + refundNo);
        return refund;
    }

    private RefundOrder storeOrLoad(RefundOrder candidate) {
        refunds.saveIfAbsent(candidate);
        RefundOrder current = refunds.lockByOrderId(candidate.getOrderId());
        current.assertOwner(candidate.getUserId());
        current.assertPayment(candidate.getOrderId(), candidate.getRefundAmount());
        return current;
    }
}
