package com.github.chenzm77.payment.trigger.mq;

import com.github.chenzm77.payment.api.command.RefundPaymentCommand;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 资金退款命令：payment.command.topic:RefundPayment */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_PAYMENT,
        consumerGroup = "payment-refund-v1")
public class RefundPaymentConsumer implements RocketMQListener<RefundPaymentCommand> {

    @Resource
    private PaymentApplicationService paymentApplicationService;

    @Override
    public void onMessage(RefundPaymentCommand command) {
        paymentApplicationService.refundPayment(RefundPaymentCommandDTO.builder()
                .refundNo(command.getRefundNo()).orderId(command.getOrderId())
                .refundReason(command.getRefundReason()).build());
    }
}
