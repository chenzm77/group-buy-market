package com.github.chenzm77.order.infrastructure.adapter.id;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SegmentOrderIdGeneratorTest {

    private SegmentOrderIdGenerator generator;

    @AfterEach
    void tearDown() {
        if (generator != null) {
            generator.shutdown();
        }
    }

    @Test
    void shouldUseAllocatorConstructorWhenCreatedBySpring() {
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public SegmentAllocator.Range allocate(String bizTag) {
                return new SegmentAllocator.Range(1, 1000);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getBeanFactory().registerSingleton("segmentAllocator", allocator);
            context.register(SegmentOrderIdGenerator.class);
            context.refresh();
            SegmentOrderIdGenerator wiredGenerator = context.getBean(SegmentOrderIdGenerator.class);
            assertEquals(1L, wiredGenerator.allocate("test-request"));
        }
    }

    @Test
    void shouldIssueEveryIdOnceUnderConcurrency() throws Exception {
        SegmentAllocator.Range segment = new SegmentAllocator.Range(1, 1000);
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
            assertEquals(-1L, segment.nextId());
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
            public SegmentAllocator.Range allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                long startId = (allocation - 1L) * 10L + 1L;
                if (allocation == 2) {
                    prefetched.countDown();
                }
                return new SegmentAllocator.Range(startId, startId + 9L);
            }
        };
        generator = new SegmentOrderIdGenerator(allocator, Executors.newSingleThreadExecutor());

        for (long expected = 1; expected <= 8; expected++) {
            assertEquals(expected, generator.allocate("test-request"));
        }
        assertTrue(prefetched.await(2, TimeUnit.SECONDS));
        for (long expected = 9; expected <= 12; expected++) {
            assertEquals(expected, generator.allocate("test-request"));
        }
        assertEquals(2, allocations.get());
    }

    @Test
    void shouldAllocateSynchronouslyAndResetCooldownWhenCurrentIsExhausted() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        AtomicReference<Thread> fallbackThread = new AtomicReference<>();
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public SegmentAllocator.Range allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                if (allocation == 1) {
                    return new SegmentAllocator.Range(1, 10);
                }
                if (allocation == 2) {
                    throw new IllegalStateException("database temporarily unavailable");
                }
                if (allocation == 3) fallbackThread.set(Thread.currentThread());
                long startId = (allocation - 2L) * 10L + 1L;
                return new SegmentAllocator.Range(startId, startId + 9L);
            }
        };
        ExecutorService prefetchExecutor = Executors.newSingleThreadExecutor();
        generator = new SegmentOrderIdGenerator(allocator, prefetchExecutor, () -> 0L);

        issueIds(1, 8);
        awaitPrefetch(prefetchExecutor);
        assertEquals(9, generator.allocate("test-request"));
        assertEquals(10, generator.allocate("test-request"));
        assertEquals(11, generator.allocate("test-request"));
        assertEquals(3, allocations.get());
        assertSame(Thread.currentThread(), fallbackThread.get());

        issueIds(12, 18);
        awaitPrefetch(prefetchExecutor);
        assertEquals(4, allocations.get());
    }

    @Test
    void shouldRetryFailedPrefetchAfterCooldownWhileCurrentHasIds() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        AtomicLong now = new AtomicLong();
        AtomicReference<Thread> retryThread = new AtomicReference<>();
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public SegmentAllocator.Range allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                if (allocation == 1) return new SegmentAllocator.Range(1, 1000);
                if (allocation == 2) throw new IllegalStateException("temporary database failure");
                retryThread.set(Thread.currentThread());
                return new SegmentAllocator.Range(1001, 2000);
            }
        };
        ExecutorService prefetchExecutor = Executors.newSingleThreadExecutor();
        generator = new SegmentOrderIdGenerator(allocator, prefetchExecutor, now::get);

        issueIds(1, 800);
        awaitPrefetch(prefetchExecutor);
        assertEquals(801, generator.allocate("test-request"));

        now.set(TimeUnit.MILLISECONDS.toNanos(99));
        assertEquals(802, generator.allocate("test-request"));
        awaitPrefetch(prefetchExecutor);
        assertEquals(2, allocations.get());

        now.set(TimeUnit.MILLISECONDS.toNanos(100));
        assertEquals(803, generator.allocate("test-request"));
        awaitPrefetch(prefetchExecutor);
        assertEquals(3, allocations.get());
        assertNotSame(Thread.currentThread(), retryThread.get());

        now.set(TimeUnit.SECONDS.toNanos(1));
        issueIds(804, 1001);
        assertEquals(3, allocations.get());
    }

    @Test
    void shouldOnlySubmitOneRetryUnderConcurrency() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        AtomicLong now = new AtomicLong();
        CountDownLatch retryStarted = new CountDownLatch(1);
        CountDownLatch releaseRetry = new CountDownLatch(1);
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public SegmentAllocator.Range allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                if (allocation == 1) return new SegmentAllocator.Range(1, 1000);
                if (allocation == 2) throw new IllegalStateException("temporary database failure");
                retryStarted.countDown();
                try {
                    if (!releaseRetry.await(2, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("retry was not released");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
                return new SegmentAllocator.Range(1001, 2000);
            }
        };
        ExecutorService prefetchExecutor = Executors.newSingleThreadExecutor();
        generator = new SegmentOrderIdGenerator(allocator, prefetchExecutor, now::get);
        ExecutorService callers = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        try {
            issueIds(1, 800);
            awaitPrefetch(prefetchExecutor);
            assertEquals(801, generator.allocate("test-request"));
            now.set(TimeUnit.MILLISECONDS.toNanos(100));

            List<Future<Long>> futures = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                futures.add(callers.submit(() -> {
                    start.await();
                    return generator.allocate("test-request");
                }));
            }
            start.countDown();
            Set<Long> ids = new HashSet<>();
            for (Future<Long> future : futures) {
                ids.add(future.get(2, TimeUnit.SECONDS));
            }
            assertEquals(16, ids.size());
            assertTrue(retryStarted.await(2, TimeUnit.SECONDS));
            assertEquals(3, allocations.get());

            now.set(TimeUnit.SECONDS.toNanos(1));
            issueIds(818, 850);
            releaseRetry.countDown();
            awaitPrefetch(prefetchExecutor);
            assertEquals(3, allocations.get());
        } finally {
            releaseRetry.countDown();
            callers.shutdownNow();
        }
    }

    @Test
    void shouldRestartCooldownAfterEachFailedPrefetch() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        AtomicLong now = new AtomicLong();
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public SegmentAllocator.Range allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                if (allocation == 1) return new SegmentAllocator.Range(1, 1000);
                if (allocation <= 3) throw new IllegalStateException("temporary database failure");
                return new SegmentAllocator.Range(1001, 2000);
            }
        };
        ExecutorService prefetchExecutor = Executors.newSingleThreadExecutor();
        generator = new SegmentOrderIdGenerator(allocator, prefetchExecutor, now::get);

        issueIds(1, 800);
        awaitPrefetch(prefetchExecutor);
        assertEquals(801, generator.allocate("test-request"));
        now.set(TimeUnit.MILLISECONDS.toNanos(100));
        assertEquals(802, generator.allocate("test-request"));
        awaitPrefetch(prefetchExecutor);
        assertEquals(3, allocations.get());

        assertEquals(803, generator.allocate("test-request"));
        now.set(TimeUnit.MILLISECONDS.toNanos(199));
        assertEquals(804, generator.allocate("test-request"));
        awaitPrefetch(prefetchExecutor);
        assertEquals(3, allocations.get());

        now.set(TimeUnit.MILLISECONDS.toNanos(200));
        assertEquals(805, generator.allocate("test-request"));
        awaitPrefetch(prefetchExecutor);
        assertEquals(4, allocations.get());
    }

    @Test
    void shouldThrottleRejectedPrefetchAndRetry() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        AtomicInteger submissions = new AtomicInteger();
        AtomicLong now = new AtomicLong();
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public SegmentAllocator.Range allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                return new SegmentAllocator.Range((allocation - 1L) * 1000 + 1, allocation * 1000L);
            }
        };
        ExecutorService prefetchExecutor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>()) {
            @Override
            public void execute(Runnable command) {
                if (submissions.incrementAndGet() == 1) {
                    throw new RejectedExecutionException("simulated rejection");
                }
                super.execute(command);
            }
        };
        generator = new SegmentOrderIdGenerator(allocator, prefetchExecutor, now::get);

        issueIds(1, 800);
        now.set(TimeUnit.MILLISECONDS.toNanos(99));
        assertEquals(801, generator.allocate("test-request"));
        assertEquals(1, submissions.get());
        assertEquals(1, allocations.get());

        now.set(TimeUnit.MILLISECONDS.toNanos(100));
        assertEquals(802, generator.allocate("test-request"));
        awaitPrefetch(prefetchExecutor);
        assertEquals(2, allocations.get());
    }

    @Test
    void shouldIssueEveryIdOnceAcrossConcurrentSegmentSwitches() throws Exception {
        AtomicInteger allocations = new AtomicInteger();
        SegmentAllocator allocator = new SegmentAllocator() {
            @Override
            public SegmentAllocator.Range allocate(String bizTag) {
                int allocation = allocations.incrementAndGet();
                return new SegmentAllocator.Range((allocation - 1L) * 31 + 1, allocation * 31L);
            }
        };
        generator = new SegmentOrderIdGenerator(allocator, Executors.newSingleThreadExecutor());
        ExecutorService callers = Executors.newFixedThreadPool(8);
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(callers.submit(() -> {
                    for (int j = 0; j < 1000; j++) {
                        assertTrue(ids.add(generator.allocate("test-request")), "duplicate ID");
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
            assertEquals(8000, ids.size());
            for (long id = 1; id <= 8000; id++) {
                assertTrue(ids.contains(id), "missing ID " + id);
            }
        } finally {
            callers.shutdownNow();
        }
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

    private void issueIds(long startId, long endId) {
        for (long expected = startId; expected <= endId; expected++) {
            assertEquals(expected, generator.allocate("test-request"));
        }
    }

    private void awaitPrefetch(ExecutorService executor) throws Exception {
        executor.submit(() -> {}).get(2, TimeUnit.SECONDS);
    }
}
