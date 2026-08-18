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

        String id = writer.publish("groupbuy.event.topic", "TeamOpened",
                new Payload(10L), 2, "10", "TeamOpened:10", null);

        ArgumentCaptor<MqOutboxPO> captor = ArgumentCaptor.forClass(MqOutboxPO.class);
        verify(repository).insert(captor.capture());
        assertEquals("PENDING", captor.getValue().getStatus());
        assertEquals(2, captor.getValue().getSchemaVersion());
        verify(dispatcher).dispatch(id);
    }

    private static class Payload {
        private final Long teamId;
        private Payload(Long teamId) { this.teamId = teamId; }
        public Long getTeamId() { return teamId; }
    }
}
