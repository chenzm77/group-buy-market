package com.github.chenzm77.payment.trigger.mq;

import com.github.chenzm77.payment.app.integration.inbound.command.ClosePaymentCommandMessage;
import com.github.chenzm77.payment.app.service.PaymentReconciliationService;
import com.github.chenzm77.payment.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** 取消支付命令：payment.command.topic:ClosePayment */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_COMMAND,
        selectorExpression = Constants.MqTag.CLOSE_PAYMENT,
        consumerGroup = "payment-close-v1")
public class ClosePaymentCommandConsumer implements RocketMQListener<ClosePaymentCommandMessage> {

    @Resource
    private PaymentReconciliationService reconciliation;

    @Override
    public void onMessage(ClosePaymentCommandMessage command) {
        reconciliation.closePayment(command.getOrderId());
    }
}
