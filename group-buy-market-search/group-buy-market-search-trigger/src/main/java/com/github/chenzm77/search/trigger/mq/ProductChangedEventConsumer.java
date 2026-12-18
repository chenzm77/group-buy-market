package com.github.chenzm77.search.trigger.mq;

import com.github.chenzm77.search.app.integration.inbound.event.ProductChangedEventMessage;
import com.github.chenzm77.search.app.service.SearchApplicationService;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = "goods-event-topic",
        selectorExpression = "ProductChanged",
        consumerGroup = "search-product-changed-v1")
public class ProductChangedEventConsumer implements RocketMQListener<ProductChangedEventMessage> {
    @Resource private SearchApplicationService searchApplicationService;
    @Override public void onMessage(ProductChangedEventMessage message) {
        if (message.getSpuId() != null && message.getChangeType() != null) {
            searchApplicationService.handleProductChanged(message);
        }
    }
}