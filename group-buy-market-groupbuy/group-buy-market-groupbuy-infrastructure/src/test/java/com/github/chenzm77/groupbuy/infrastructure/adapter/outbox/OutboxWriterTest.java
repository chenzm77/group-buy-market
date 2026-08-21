package com.github.chenzm77.groupbuy.infrastructure.adapter.outbox;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.MqOutboxPO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class OutboxWriterTest {
    @Test
    void writesPendingRecordBeforeDispatch() {
        OutboxRepository repository = mock(OutboxRepository.class);
        OutboxDispatcher dispatcher = mock(OutboxDispatcher.class);
        OutboxWriter writer = new OutboxWriter();
        ReflectionTestUtils.setField(writer, "repository", repository);
        ReflectionTestUtils.setField(writer, "dispatcher", dispatcher);

        String id = writer.publish("groupbuy.event.topic", "TeamSucceeded",
                new Payload(10L), "10", "TeamSucceeded:10", "10");

        ArgumentCaptor<MqOutboxPO> captor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(repository).insert(captor.capture());
        MqOutboxPO po = captor.getValue();
        assertEquals("PENDING", po.getStatus());
        assertEquals(2, po.getSchemaVersion());
        assertEquals("10", po.getShardingKey()); // shardingKey 由调用方传
        assertEquals("TeamSucceeded:10", po.getDedupKey());
        verify(dispatcher).dispatch(id);
    }

    @Test
    void delayCommandUsesV1SchemaForCloseExpiredTeam() {
        OutboxRepository repository = mock(OutboxRepository.class);
        OutboxDispatcher dispatcher = mock(OutboxDispatcher.class);
        OutboxWriter writer = new OutboxWriter();
        ReflectionTestUtils.setField(writer, "repository", repository);
        ReflectionTestUtils.setField(writer, "dispatcher", dispatcher);

        writer.publishDelay("groupbuy.command.topic", "CloseExpiredTeam",
                new Payload(10L), "10", "CloseExpiredTeam:10", "10", 1000L);

        ArgumentCaptor<MqOutboxPO> captor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(repository).insert(captor.capture());
        MqOutboxPO po = captor.getValue();
        assertEquals(1, po.getSchemaVersion()); // CloseExpiredTeam 为 v1
        assertEquals(Long.valueOf(1000L), po.getDeliverAt());
    }

    private static class Payload {
        private final Long teamId;
        private Payload(Long teamId) { this.teamId = teamId; }
        public Long getTeamId() { return teamId; }
    }
}
