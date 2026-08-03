package com.github.chenzm77.search.trigger.mq;

import com.github.chenzm77.search.app.service.SearchApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Map;

@Component
@RocketMQMessageListener(topic = "goods.event.topic",
        consumerGroup = "search-product-changed-consumer")
public class ProductChangedConsumer implements RocketMQListener<Map> {

    @Resource
    private SearchApplicationService searchApplicationService;

    @Override
    public void onMessage(Map event) {
        Long spuId = toLong(event.get("spuId"));
        String changeType = event.get("changeType") != null ? event.get("changeType").toString() : null;
        if (spuId != null && changeType != null) {
            searchApplicationService.handleProductChanged(spuId, changeType);
        }
    }

    private Long toLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        return null;
    }
}
