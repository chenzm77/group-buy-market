package com.github.chenzm77.refund.trigger.mq;

import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Map;

/**
 * 消费 payment 服务的 PaymentRefundedEvent，完成退款单 REFUNDING→SUCCESS。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_EVENT,
        consumerGroup = "refund-payment-refunded-consumer")
public class PaymentRefundedConsumer implements RocketMQListener<Map> {

    @Resource
    private RefundApplicationService refundApplicationService;

    @Override
    public void onMessage(Map event) {
        String refundNo = (String) event.get("refundNo");
        if (refundNo != null) {
            refundApplicationService.handlePaymentRefunded(refundNo);
        }
    }
}