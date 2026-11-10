package com.github.chenzm77.user.infrastructure.util.segment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

@Slf4j
@Component
public class SegmentIdGenerator {

    private static final long PREFETCH_RETRY_DELAY_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    private final SegmentAllocator segmentAllocator;
    private final ExecutorService prefetchExecutor;
    private final LongSupplier nanoTime;

    private final ConcurrentMap<String, SegmentBuffer> buffers = new ConcurrentHashMap<>();

    @Autowired
    public SegmentIdGenerator(SegmentAllocator segmentAllocator) {
        this(segmentAllocator, newPrefetchExecutor());
    }

    SegmentIdGenerator(SegmentAllocator segmentAllocator, ExecutorService prefetchExecutor) {
        this(segmentAllocator, prefetchExecutor, System::nanoTime);
    }

    SegmentIdGenerator(SegmentAllocator segmentAllocator, ExecutorService prefetchExecutor, LongSupplier nanoTime) {
        this.segmentAllocator = segmentAllocator;
        this.prefetchExecutor = prefetchExecutor;
        this.nanoTime = nanoTime;
    }

    public long nextId(String bizTag) {

        SegmentBuffer buffer = buffers.computeIfAbsent(bizTag, key -> new SegmentBuffer());

        while (true) {
            Segment current = buffer.current;
            if (current == null) {
                initializeCurrent(bizTag, buffer);
                continue;
            }

            long id = current.nextId();
            if (id != Segment.EXHAUSTED) {
                if (current.shouldPrefetch()) {
                    prefetchNext(bizTag, buffer, current);
                }
                return id;
            }

            switchSegment(bizTag, buffer, current);
        }
    }

    private void initializeCurrent(String bizTag, SegmentBuffer buffer) {
        synchronized (buffer.switchLock) {
            if (buffer.current == null) {
                buffer.current = segmentAllocator.allocate(bizTag);
            }
        }
    }

    private void prefetchNext(String bizTag, SegmentBuffer buffer, Segment expectedCurrent) {
        CompletableFuture<Segment> next = buffer.next;
        if (next != null && !next.isCompletedExceptionally()) {
            return;
        }
        long nextRetryAtNanos = buffer.nextRetryAtNanos;
        if (nextRetryAtNanos != 0 && nanoTime.getAsLong() - nextRetryAtNanos < 0) {
            return;
        }
        synchronized (buffer.switchLock) {
            if (buffer.current != expectedCurrent || !expectedCurrent.shouldPrefetch()) {
                return;
            }
            next = buffer.next;
            if (next != null && !next.isCompletedExceptionally()) {
                return;
            }
            long now = nanoTime.getAsLong();
            if (next != null && buffer.nextRetryAtNanos == 0) {
                // Keep the failed future until a later request is allowed to replace it.
                buffer.nextRetryAtNanos = now + PREFETCH_RETRY_DELAY_NANOS;
                return;
            }
            if (buffer.nextRetryAtNanos != 0 && now - buffer.nextRetryAtNanos < 0) {
                return;
            }
            try {
                buffer.next = CompletableFuture.supplyAsync(
                        () -> segmentAllocator.allocate(bizTag), prefetchExecutor);
                buffer.nextRetryAtNanos = 0;
            } catch (RejectedExecutionException exception) {
                buffer.nextRetryAtNanos = now + PREFETCH_RETRY_DELAY_NANOS;
                log.warn("ID segment prefetch task rejected, bizTag={}", bizTag, exception);
            }
        }
    }

    private void switchSegment(String bizTag, SegmentBuffer buffer, Segment exhaustedCurrent) {
        synchronized (buffer.switchLock) {
            if (buffer.current != exhaustedCurrent) {
                return;
            }

            Segment replacement = awaitPrefetchedSegment(bizTag, buffer.next);
            if (replacement == null) {
                replacement = segmentAllocator.allocate(bizTag);
            }
            buffer.next = null;
            buffer.nextRetryAtNanos = 0;
            buffer.current = replacement;
        }
    }

    private Segment awaitPrefetchedSegment(String bizTag, CompletableFuture<Segment> nextFuture) {
        if (nextFuture == null) {
            return null;
        }
        try {
            return nextFuture.join();
        } catch (CompletionException | CancellationException exception) {
            log.warn("ID segment prefetch failed, fallback to synchronous allocation, bizTag={}",
                    bizTag, exception.getCause() == null ? exception : exception.getCause());
            return null;
        }
    }

    @PreDestroy
    public void shutdownPrefetchExecutor() {
        prefetchExecutor.shutdownNow();
    }

    private static ExecutorService newPrefetchExecutor() {
        return Executors.newFixedThreadPool(2, new PrefetchThreadFactory());
    }

    private static class PrefetchThreadFactory implements ThreadFactory {

        private final AtomicInteger sequence = new AtomicInteger();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable,
                    "user-id-segment-prefetch-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
