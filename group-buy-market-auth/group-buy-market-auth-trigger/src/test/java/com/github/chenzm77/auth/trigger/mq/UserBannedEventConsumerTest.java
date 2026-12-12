package com.github.chenzm77.auth.trigger.mq;

import com.github.chenzm77.auth.app.integration.inbound.event.UserBannedEventMessage;
import com.github.chenzm77.auth.app.session.AuthApplicationService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class UserBannedEventConsumerTest {
    @Test
    void failedMarkerWriteEscapesForRedelivery() {
        var auth = mock(AuthApplicationService.class);
        var consumer = new UserBannedEventConsumer(auth);
        var event = new UserBannedEventMessage();
        event.setUserId(9L);
        doThrow(new IllegalStateException("unavailable")).doNothing().when(auth).recordAccountBan(9L);
        assertThrows(IllegalStateException.class, () -> consumer.onMessage(event));
        consumer.onMessage(event);
        verify(auth, times(2)).recordAccountBan(9L);
    }
}
