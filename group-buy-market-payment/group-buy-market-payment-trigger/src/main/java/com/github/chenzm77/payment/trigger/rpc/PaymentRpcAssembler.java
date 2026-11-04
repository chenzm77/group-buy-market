package com.github.chenzm77.payment.trigger.rpc;

import com.github.chenzm77.payment.api.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.dto.PaymentDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentResponseDTO;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class PaymentRpcAssembler {

    private PaymentRpcAssembler() {
    }

    static CreatePaymentResponseDTO toCreateResponse(PaymentOrder paymentOrder) {
        return CreatePaymentResponseDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .channel(paymentOrder.getChannel())
                .status(paymentOrder.getStatus())
                .payForm(paymentOrder.getPayForm())
                .payUrl(paymentOrder.getPayUrl())
                .build();
    }

    static RefundPaymentResponseDTO toRefundResponse(PaymentOrder paymentOrder) {
        return RefundPaymentResponseDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .status(paymentOrder.getStatus())
                .channelOrderNo(paymentOrder.getChannelOrderNo())
                .build();
    }

    static PaymentDTO toPaymentDTO(PaymentOrder paymentOrder) {
        return PaymentDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .channel(paymentOrder.getChannel())
                .amount(paymentOrder.getAmount())
                .subject(paymentOrder.getSubject())
                .payForm(paymentOrder.getPayForm())
                .payUrl(paymentOrder.getPayUrl())
                .status(paymentOrder.getStatus())
                .channelOrderNo(paymentOrder.getChannelOrderNo())
                .channelResponse(paymentOrder.getChannelResponse())
                .callbackTime(paymentOrder.getCallbackTime())
                .createTime(paymentOrder.getCreateTime())
                .updateTime(paymentOrder.getUpdateTime())
                .build();
    }
}

