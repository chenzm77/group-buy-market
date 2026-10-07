package com.github.chenzm77.search.trigger.mq;

import com.github.chenzm77.search.app.integration.inbound.event.ProductSalesChangedEventMessage;
import com.github.chenzm77.search.app.service.SearchApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** 消费销量变化：goods.event.topic:ProductSalesChanged → 局部更新销量字段 */
@Component
@RocketMQMessageListener(topic = "goods.event.topic",
        selectorExpression = "ProductSalesChanged",
        consumerGroup = "search-product-sales-changed-v1")
public class ProductSalesChangedEventConsumer implements RocketMQListener<ProductSalesChangedEventMessage> {
    @Resource private SearchApplicationService searchApplicationService;
    @Override public void onMessage(ProductSalesChangedEventMessage message) {
        if (message.getSpuId() == null) return;
        searchApplicationService.updateSalesProjection(message.getSpuId(), message.getEffectiveSaleQuantity(),
                message.getRefundedQuantity(), message.getNetSaleQuantity(), message.getProjectionVersion());
    }
}