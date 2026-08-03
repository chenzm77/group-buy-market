package com.github.chenzm77.payment.trigger.mq;

import com.github.chenzm77.payment.api.command.RefundPaymentCommand;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.app.service.PaymentApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 消费 refund 服务的 RefundPaymentCommand，执行资金退款。
 */
@Component
@RocketMQMessageListener(topic = "payment.command.topic",
        consumerGroup = "payment-refund-consumer")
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
