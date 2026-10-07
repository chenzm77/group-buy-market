package com.github.chenzm77.goods.infrastructure.util.segment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
public class SegmentIdGenerator {
    private final SegmentAllocator allocator;
    private final ExecutorService executor;
    private final ConcurrentMap<String, SegmentBuffer> buffers = new ConcurrentHashMap<>();

    public SegmentIdGenerator(SegmentAllocator allocator) {
        this.allocator = allocator;
        this.executor = Executors.newFixedThreadPool(2, new PrefetchThreadFactory());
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
        if (buffer.next != null) return;
        synchronized (buffer.switchLock) {
            if (buffer.current != expectedCurrent || buffer.next != null || !expectedCurrent.shouldPrefetch()) return;
            try {
                buffer.next = CompletableFuture.supplyAsync(() -> allocator.allocate(bizTag), executor);
            } catch (RejectedExecutionException e) {
                log.warn("ID segment prefetch rejected, bizTag={}", bizTag, e);
            }
        }
    }

    private void switchSegment(String bizTag, SegmentBuffer buffer, Segment exhaustedCurrent) {
        synchronized (buffer.switchLock) {
            if (buffer.current != exhaustedCurrent) return;
            Segment replacement = await(buffer.next, bizTag);
            if (replacement == null) replacement = allocator.allocate(bizTag);
            buffer.next = null;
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
