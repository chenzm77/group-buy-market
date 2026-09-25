package com.github.chenzm77.user.infrastructure.util.segment;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SegmentIdGeneratorTest {

    private SegmentIdGenerator generator;

    @AfterEach
    void tearDown() {
        if (generator != null) {
            generator.shutdownPrefetchExecutor();
        }
    }

    @Test
    void shouldIssueEveryIdOnceUnderConcurrency() throws Exception {
        Segment segment = new Segment(1, 1000);
        ExecutorService executor = Executors.newFixedThreadPool(16);
        try {
            List<Future<Long>> futures = new ArrayList<>();
            for (int i = 0; i < 1000; i++) {
                futures.add(executor.submit(segment::nextId));
            }

            Set<Long> ids = new HashSet<>();
            for (Future<Long> future : futures) {
                ids.add(future.get());
            }
            assertEquals(1000, ids.size());
            assertEquals(Segment.EXHAUSTED, segment.nextId());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldPrefetchAtEightyPercentAndSwitchSegments() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        CountDownLatch prefetched = new CountDownLatch(1);
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public Segment allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                long startId = (allocation - 1L) * 10L + 1L;
                if (allocation == 2) {
                    prefetched.countDown();
                }
                return new Segment(startId, startId + 9L);
            }
        };
        generator = new SegmentIdGenerator(allocator, Executors.newSingleThreadExecutor());

        for (long expected = 1; expected <= 8; expected++) {
            assertEquals(expected, generator.nextId(SegmentBizTag.USER));
        }
        assertTrue(prefetched.await(2, TimeUnit.SECONDS));
        for (long expected = 9; expected <= 12; expected++) {
            assertEquals(expected, generator.nextId(SegmentBizTag.USER));
        }
        assertEquals(2, allocations.get());
    }

    @Test
    void shouldAllocateSynchronouslyWhenPrefetchFails() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        CountDownLatch failedPrefetch = new CountDownLatch(1);
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public Segment allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                if (allocation == 1) {
                    return new Segment(1, 10);
                }
                if (allocation == 2) {
                    failedPrefetch.countDown();
                    throw new IllegalStateException("database temporarily unavailable");
                }
                return new Segment(11, 20);
            }
        };
        generator = new SegmentIdGenerator(allocator, Executors.newSingleThreadExecutor());

        for (long expected = 1; expected <= 8; expected++) {
            assertEquals(expected, generator.nextId(SegmentBizTag.USER));
        }
        assertTrue(failedPrefetch.await(2, TimeUnit.SECONDS));
        assertEquals(9, generator.nextId(SegmentBizTag.USER));
        assertEquals(10, generator.nextId(SegmentBizTag.USER));
        assertEquals(11, generator.nextId(SegmentBizTag.USER));
        assertEquals(3, allocations.get());
    }
}