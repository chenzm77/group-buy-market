package com.github.chenzm77.search.trigger.mq;

import com.github.chenzm77.search.app.service.SearchApplicationService;
import com.github.chenzm77.search.trigger.mq.dto.ProductSalesChangedMessage;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 消费销量变化：goods.event.topic:ProductSalesChanged → 局部更新销量字段 */
@Component
@RocketMQMessageListener(topic = "goods.event.topic",
        selectorExpression = "ProductSalesChanged",
        consumerGroup = "search-product-sales-changed-v1")
public class ProductSalesChangedConsumer implements RocketMQListener<ProductSalesChangedMessage> {

    @Resource
    private SearchApplicationService searchApplicationService;

    @Override
    public void onMessage(ProductSalesChangedMessage message) {
        if (message.getSpuId() == null) {
            return;
        }
        searchApplicationService.updateSalesProjection(
                message.getSpuId(),
                message.getEffectiveSaleQuantity(),
                message.getRefundedQuantity(),
                message.getNetSaleQuantity(),
                message.getProjectionVersion());
    }
}
