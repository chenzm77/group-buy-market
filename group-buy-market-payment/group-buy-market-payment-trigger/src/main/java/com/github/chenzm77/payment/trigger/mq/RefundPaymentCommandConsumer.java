package com.github.chenzm77.payment.trigger.mq;

import com.github.chenzm77.payment.app.integration.inbound.command.RefundPaymentCommandMessage;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import com.github.chenzm77.payment.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** 资金退款命令：payment.command.topic:RefundPayment */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_PAYMENT,
        consumerGroup = "payment-refund-v1")
public class RefundPaymentCommandConsumer implements RocketMQListener<RefundPaymentCommandMessage> {

    @Resource
    private PaymentApplicationService paymentApplicationService;

    @Override
    public void onMessage(RefundPaymentCommandMessage command) {
        paymentApplicationService.refundPayment(command.getOrderId(), command.getRefundNo(), command.getRefundReason());
    }
}
