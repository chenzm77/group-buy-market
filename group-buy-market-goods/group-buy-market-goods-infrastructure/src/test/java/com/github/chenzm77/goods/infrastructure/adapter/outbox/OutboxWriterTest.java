package com.github.chenzm77.goods.infrastructure.adapter.outbox;

import com.github.chenzm77.goods.infrastructure.dao.po.MqOutboxPO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

class OutboxWriterTest {
    @Test
    void writesPendingRecordBeforeDispatch() {
        OutboxRepository repository = mock(OutboxRepository.class);
        OutboxDispatcher dispatcher = mock(OutboxDispatcher.class);
        OutboxWriter writer = new OutboxWriter();
        ReflectionTestUtils.setField(writer, "repository", repository);
        ReflectionTestUtils.setField(writer, "dispatcher", dispatcher);

        String id = writer.publish("goods.event.topic", "ProductSalesChanged",
                new Payload(10L), "10", "ProductSalesChanged:10:2", "10");

        ArgumentCaptor<MqOutboxPO> record = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(repository).insert(record.capture());
        assertEquals("PENDING", record.getValue().getStatus());
        assertEquals(1, record.getValue().getSchemaVersion());
        assertEquals("ProductSalesChanged:10:2", record.getValue().getDedupKey());
        verify(dispatcher).dispatch(id);
    }

    @Test
    void productChangedAllowsEveryCommittedConfigurationChange() {
        OutboxRepository repository = mock(OutboxRepository.class);
        OutboxDispatcher dispatcher = mock(OutboxDispatcher.class);
        OutboxWriter writer = new OutboxWriter();
        ReflectionTestUtils.setField(writer, "repository", repository);
        ReflectionTestUtils.setField(writer, "dispatcher", dispatcher);

        writer.publish("goods.event.topic", "ProductChanged", new Payload(10L), "10", null, "10");

        ArgumentCaptor<MqOutboxPO> record = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(repository).insert(record.capture());
        assertNull(record.getValue().getDedupKey());
    }

    private static class Payload {
        private final Long spuId;
        private Payload(Long spuId) { this.spuId = spuId; }
        public Long getSpuId() { return spuId; }
    }
}
