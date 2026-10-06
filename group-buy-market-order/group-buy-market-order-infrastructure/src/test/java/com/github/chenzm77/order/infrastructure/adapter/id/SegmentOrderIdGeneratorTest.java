package com.github.chenzm77.order.infrastructure.adapter.id;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SegmentOrderIdGeneratorTest {
    private SegmentOrderIdGenerator generator;

    @AfterEach
    void tearDown() {
        if (generator != null) generator.shutdown();
    }

    @Test
    void allocateUsesOneLocalSegmentForDifferentRequestIds() {
        SegmentAllocator allocator = mock(SegmentAllocator.class);
        when(allocator.allocate("order")).thenReturn(new SegmentAllocator.Range(10001L, 11000L));
        generator = new SegmentOrderIdGenerator(allocator);

        assertEquals(Long.valueOf(10001L), generator.allocate("request-1"));
        assertEquals(Long.valueOf(10002L), generator.allocate("request-2"));
        verify(allocator).allocate("order");
    }
}
