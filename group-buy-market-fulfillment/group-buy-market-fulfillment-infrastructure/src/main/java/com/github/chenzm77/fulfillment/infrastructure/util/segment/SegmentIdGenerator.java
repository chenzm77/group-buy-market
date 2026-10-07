package com.github.chenzm77.fulfillment.infrastructure.util.segment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
public class SegmentIdGenerator {
    private static final String BIZ_TAG = "fulfillment_order";
    private final SegmentAllocator allocator;
    private final ExecutorService executor;
    private final Buffer buffer = new Buffer();

    public SegmentIdGenerator(SegmentAllocator allocator) {
        this.allocator = allocator;
        this.executor = Executors.newFixedThreadPool(2, new PrefetchThreadFactory());
    }

    public long nextId() {
        while (true) {
            SegmentAllocator.Range current = buffer.current;
            if (current == null) {
                synchronized (buffer.lock) {
                    if (buffer.current == null) buffer.current = allocator.allocate(BIZ_TAG);
                }
                continue;
            }
            long id = current.nextId();
            if (id != -1L) {
                if (current.shouldPrefetch()) prefetch(current);
                return id;
            }
            switchRange(current);
        }
    }

    private void prefetch(SegmentAllocator.Range expected) {
        if (buffer.next != null) return;
        synchronized (buffer.lock) {
            if (buffer.current != expected || buffer.next != null || !expected.shouldPrefetch()) return;
            try {
                buffer.next = CompletableFuture.supplyAsync(() -> allocator.allocate(BIZ_TAG), executor);
            } catch (RejectedExecutionException e) {
                log.warn("Fulfillment ID segment prefetch rejected", e);
            }
        }
    }

    private void switchRange(SegmentAllocator.Range exhausted) {
        synchronized (buffer.lock) {
            if (buffer.current != exhausted) return;
            SegmentAllocator.Range replacement = null;
            if (buffer.next != null) {
                try {
                    replacement = buffer.next.join();
                } catch (CompletionException | CancellationException e) {
                    log.warn("Fulfillment ID segment prefetch failed", e);
                }
            }
            if (replacement == null) replacement = allocator.allocate(BIZ_TAG);
            buffer.next = null;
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
    }

    private static final class PrefetchThreadFactory implements ThreadFactory {
        private final AtomicInteger sequence = new AtomicInteger();
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "fulfillment-id-segment-prefetch-" + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
