package com.github.chenzm77.order.trigger.job;

import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.process.OrderCreationTxSupport;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.stream.LongStream;

import static org.mockito.Mockito.*;

class OrderCreationRecoveryJobTest {
    @Test
    void skipsFailedItemContinuesToNextPageAndWrapsAround() {
        var repository = mock(OrderCreationProcessRepository.class);
        var transactions = mock(OrderCreationTxSupport.class);
        var job = new OrderCreationRecoveryJob();
        ReflectionTestUtils.setField(job, "processRepository", repository);
        ReflectionTestUtils.setField(job, "txSupport", transactions);
        var page = LongStream.rangeClosed(1, 100)
                .mapToObj(id -> OrderCreationProcessState.builder().orderId(id).build()).toList();
        when(repository.findRecoverable(anyLong(), eq(0L), eq(100))).thenReturn(page);
        when(repository.findRecoverable(anyLong(), eq(100L), eq(100))).thenReturn(List.of());
        when(transactions.abortByRecovery(eq(page.getFirst()), anyLong())).thenThrow(new IllegalStateException());

        job.recover();
        verify(transactions).abortByRecovery(eq(page.getLast()), anyLong());
        job.recover();
        job.recover();
        verify(repository).findRecoverable(anyLong(), eq(100L), eq(100));
        verify(repository, times(2)).findRecoverable(anyLong(), eq(0L), eq(100));
    }
}
