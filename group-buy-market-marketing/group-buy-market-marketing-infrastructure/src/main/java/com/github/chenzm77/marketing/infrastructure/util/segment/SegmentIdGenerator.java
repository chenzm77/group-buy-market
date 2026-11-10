package com.github.chenzm77.marketing.infrastructure.util.segment;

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
    private final ConcurrentMap<String, Buffer> buffers = new ConcurrentHashMap<>();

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
        Buffer buffer = buffers.computeIfAbsent(bizTag, key -> new Buffer());
        while (true) {
            SegmentAllocator.Range current = buffer.current;
            if (current == null) {
                synchronized (buffer.lock) {
                    if (buffer.current == null) buffer.current = allocator.allocate(bizTag);
                }
                continue;
            }
            long id = current.nextId();
            if (id != -1L) {
                if (current.shouldPrefetch()) prefetch(bizTag, buffer, current);
                return id;
            }
            switchRange(bizTag, buffer, current);
        }
    }

    private void prefetch(String bizTag, Buffer buffer, SegmentAllocator.Range expected) {
        CompletableFuture<SegmentAllocator.Range> next = buffer.next;
        if (next != null && !next.isCompletedExceptionally()) {
            return;
        }
        long nextRetryAtNanos = buffer.nextRetryAtNanos;
        if (nextRetryAtNanos != 0 && nanoTime.getAsLong() - nextRetryAtNanos < 0) {
            return;
        }
        synchronized (buffer.lock) {
            if (buffer.current != expected || !expected.shouldPrefetch()) {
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

    private void switchRange(String bizTag, Buffer buffer, SegmentAllocator.Range exhausted) {
        synchronized (buffer.lock) {
            if (buffer.current != exhausted) return;
            SegmentAllocator.Range replacement = null;
            if (buffer.next != null) {
                try {
                    replacement = buffer.next.join();
                } catch (CompletionException | CancellationException e) {
                    log.warn("ID segment prefetch failed, bizTag={}", bizTag, e);
                }
            }
            if (replacement == null) replacement = allocator.allocate(bizTag);
            buffer.next = null;
            buffer.nextRetryAtNanos = 0;
            buffer.current = replacement;
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    private static final class Buffer {
        private final Object lock = new Object();
        private volatile SegmentAllocator.Range current;
        private volatile CompletableFuture<SegmentAllocator.Range> next;
        private volatile long nextRetryAtNanos;
    }

    private static final class PrefetchThreadFactory implements ThreadFactory {
        private final AtomicInteger sequence = new AtomicInteger();
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "marketing-id-segment-prefetch-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
