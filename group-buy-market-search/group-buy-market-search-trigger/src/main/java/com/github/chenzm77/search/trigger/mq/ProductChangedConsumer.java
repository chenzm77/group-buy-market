package com.github.chenzm77.search.trigger.mq;

import com.github.chenzm77.search.app.service.SearchApplicationService;
import com.github.chenzm77.search.trigger.mq.dto.ProductChangedEventMessage;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = "goods.event.topic",
        consumerGroup = "search-product-changed-consumer")
public class ProductChangedConsumer implements RocketMQListener<ProductChangedEventMessage> {

    @Resource
    private SearchApplicationService searchApplicationService;

    @Override
    public void onMessage(ProductChangedEventMessage message) {
        if (message.getSpuId() != null && message.getChangeType() != null) {
            searchApplicationService.handleProductChanged(message.getSpuId(), message.getChangeType());
        }
    }
}