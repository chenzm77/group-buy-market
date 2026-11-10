package com.github.chenzm77.groupbuy.infrastructure.util.segment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

@Slf4j @Component
public class SegmentIdGenerator {
    private static final long PREFETCH_RETRY_DELAY_NANOS = TimeUnit.MILLISECONDS.toNanos(100);
    private final SegmentAllocator allocator;
    private final ExecutorService executor;
    private final LongSupplier nanoTime;
    private final ConcurrentMap<String, Buffer> buffers = new ConcurrentHashMap<>();
    @Autowired
    public SegmentIdGenerator(SegmentAllocator allocator) {
        this(allocator, Executors.newFixedThreadPool(2, new Factory()));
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
        Buffer b = buffers.computeIfAbsent(bizTag, key -> new Buffer());
        while (true) {
            SegmentAllocator.Range current = b.current;
            if (current == null) { synchronized (b.lock) { if (b.current == null) b.current = allocator.allocate(bizTag); } continue; }
            long id = current.nextId();
            if (id != -1L) { if (current.shouldPrefetch()) prefetch(bizTag, b, current); return id; }
            switchRange(bizTag, b, current);
        }
    }
    private void prefetch(String tag, Buffer b, SegmentAllocator.Range expected) {
        CompletableFuture<SegmentAllocator.Range> next = b.next;
        if (next != null && !next.isCompletedExceptionally()) {
            return;
        }
        long nextRetryAtNanos = b.nextRetryAtNanos;
        if (nextRetryAtNanos != 0 && nanoTime.getAsLong() - nextRetryAtNanos < 0) {
            return;
        }
        synchronized (b.lock) {
            if (b.current != expected || !expected.shouldPrefetch()) {
                return;
            }
            next = b.next;
            if (next != null && !next.isCompletedExceptionally()) {
                return;
            }
            long now = nanoTime.getAsLong();
            if (next != null && b.nextRetryAtNanos == 0) {
                // Keep the failed future until a later request is allowed to replace it.
                b.nextRetryAtNanos = now + PREFETCH_RETRY_DELAY_NANOS;
                return;
            }
            if (b.nextRetryAtNanos != 0 && now - b.nextRetryAtNanos < 0) {
                return;
            }
            try {
                b.next = CompletableFuture.supplyAsync(
                        () -> allocator.allocate(tag), executor);
                b.nextRetryAtNanos = 0;
            } catch (RejectedExecutionException exception) {
                b.nextRetryAtNanos = now + PREFETCH_RETRY_DELAY_NANOS;
                log.warn("ID segment prefetch task rejected, bizTag={}", tag, exception);
            }
        }
    }

    private void switchRange(String tag, Buffer b, SegmentAllocator.Range exhausted) {
        synchronized (b.lock) {
            if (b.current != exhausted) return;
            SegmentAllocator.Range replacement = null;
            if (b.next != null) try { replacement = b.next.join(); }
            catch (CompletionException | CancellationException e) { log.warn("ID segment prefetch failed, bizTag={}", tag, e); }
            if (replacement == null) replacement = allocator.allocate(tag);
            b.next = null;
            b.nextRetryAtNanos = 0;
            b.current = replacement;
        }
    }
    @PreDestroy public void shutdown() { executor.shutdownNow(); }
    private static final class Buffer {
        final Object lock = new Object();
        volatile SegmentAllocator.Range current;
        volatile CompletableFuture<SegmentAllocator.Range> next;
        volatile long nextRetryAtNanos;
    }
    private static final class Factory implements ThreadFactory { private final AtomicInteger seq = new AtomicInteger();
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "groupbuy-id-segment-prefetch-" + seq.incrementAndGet()); t.setDaemon(true); return t; } }
}
