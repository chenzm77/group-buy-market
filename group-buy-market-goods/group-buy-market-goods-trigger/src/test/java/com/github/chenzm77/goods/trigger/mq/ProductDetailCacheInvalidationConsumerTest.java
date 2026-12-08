package com.github.chenzm77.goods.trigger.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.goods.app.integration.inbound.event.ProductChangedEventMessage;
import com.github.chenzm77.goods.app.integration.outbound.event.ProductChangedEvent;
import com.github.chenzm77.goods.app.port.ProductDetailCache;
import org.junit.jupiter.api.Test;
import org.redisson.client.RedisConnectionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductDetailCacheInvalidationConsumerTest {
    @Test
    void consumesProductChangesAndPropagatesRedisFailureForRedelivery() throws Exception {
        ProductDetailCache cache = mock(ProductDetailCache.class);
        var listener = new ProductDetailCacheInvalidationConsumer(cache);
        listener.onMessage(new ProductChangedEventMessage(42L, "ACTIVITY_ITEM_UPDATED"));
        verifyNoInteractions(cache);

        var mapper = new ObjectMapper();
        var event = ProductChangedEvent.builder().spuId(42L).changeType("SPU_SPECS_REPLACED").build();
        var message = mapper.readValue(mapper.writeValueAsBytes(event), ProductChangedEventMessage.class);
        doThrow(new RedisConnectionException("offline")).doNothing().when(cache).invalidate(42L);
        assertThrows(RedisConnectionException.class, () -> listener.onMessage(message));
        listener.onMessage(message);
        verify(cache, times(2)).invalidate(42L);
    }
}
