package com.github.chenzm77.goods.infrastructure.util.segment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

@Slf4j
@Component
public class SegmentIdGenerator {
    private static final long PREFETCH_RETRY_DELAY_NANOS = TimeUnit.MILLISECONDS.toNanos(100);
    private final SegmentAllocator allocator;
    private final ExecutorService executor;
    private final LongSupplier nanoTime;
    private final ConcurrentMap<String, SegmentBuffer> buffers = new ConcurrentHashMap<>();

    @Autowired
    public SegmentIdGenerator(SegmentAllocator allocator) {
        this(allocator, Executors.newFixedThreadPool(2, new PrefetchThreadFactory()));
    }

    SegmentIdGenerator(SegmentAllocator allocator, ExecutorService executor) {
        this(allocator, executor, System::nanoTime);
    }

    SegmentIdGenerator(SegmentAllocator allocator, ExecutorService executor, LongSupplier nanoTime) {
        this.allocator = allocator;
        this.executor = executor;
        this.nanoTime = nanoTime;
    }

    public long nextId(String bizTag) {
        SegmentBuffer buffer = buffers.computeIfAbsent(bizTag, key -> new SegmentBuffer());
        while (true) {
            Segment current = buffer.current;
            if (current == null) {
                synchronized (buffer.switchLock) {
                    if (buffer.current == null) buffer.current = allocator.allocate(bizTag);
                }
                continue;
            }
            long id = current.nextId();
            if (id != Segment.EXHAUSTED) {
                if (current.shouldPrefetch()) prefetch(bizTag, buffer, current);
                return id;
            }
            switchSegment(bizTag, buffer, current);
        }
    }

    private void prefetch(String bizTag, SegmentBuffer buffer, Segment expectedCurrent) {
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
                        () -> allocator.allocate(bizTag), executor);
                buffer.nextRetryAtNanos = 0;
            } catch (RejectedExecutionException exception) {
                buffer.nextRetryAtNanos = now + PREFETCH_RETRY_DELAY_NANOS;
                log.warn("ID segment prefetch task rejected, bizTag={}", bizTag, exception);
            }
        }
    }

    private void switchSegment(String bizTag, SegmentBuffer buffer, Segment exhaustedCurrent) {
        synchronized (buffer.switchLock) {
            if (buffer.current != exhaustedCurrent) return;
            Segment replacement = await(buffer.next, bizTag);
            if (replacement == null) replacement = allocator.allocate(bizTag);
            buffer.next = null;
            buffer.nextRetryAtNanos = 0;
            buffer.current = replacement;
        }
    }

    private Segment await(CompletableFuture<Segment> future, String bizTag) {
        if (future == null) return null;
        try {
            return future.join();
        } catch (CompletionException | CancellationException e) {
            log.warn("ID segment prefetch failed, fallback to synchronous allocation, bizTag={}", bizTag,
                    e.getCause() == null ? e : e.getCause());
            return null;
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    private static final class PrefetchThreadFactory implements ThreadFactory {
        private final AtomicInteger sequence = new AtomicInteger();
        @Override public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "goods-id-segment-prefetch-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
