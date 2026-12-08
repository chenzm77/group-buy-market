package com.github.chenzm77.goods.trigger.mq;

import com.github.chenzm77.goods.app.integration.inbound.event.ProductChangedEventMessage;
import com.github.chenzm77.goods.app.port.ProductDetailCache;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = "goods.event.topic", selectorExpression = "ProductChanged",
        consumerGroup = "goods-product-detail-cache-v1")
public class ProductDetailCacheInvalidationConsumer implements RocketMQListener<ProductChangedEventMessage> {
    private final ProductDetailCache cache;

    public ProductDetailCacheInvalidationConsumer(ProductDetailCache cache) {
        this.cache = cache;
    }

    @Override
    public void onMessage(ProductChangedEventMessage message) {
        // 活动单独查询。其余商品变更统一失效，Redis 异常交给 MQ 重试。
        if (!message.changeType().startsWith("ACTIVITY_")) {
            cache.invalidate(message.spuId());
        }
    }
}
