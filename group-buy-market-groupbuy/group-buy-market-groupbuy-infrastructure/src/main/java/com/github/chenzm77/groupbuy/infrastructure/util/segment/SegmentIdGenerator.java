package com.github.chenzm77.groupbuy.infrastructure.util.segment;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j @Component
public class SegmentIdGenerator {
    private final SegmentAllocator allocator;
    private final ExecutorService executor;
    private final ConcurrentMap<String, Buffer> buffers = new ConcurrentHashMap<>();
    public SegmentIdGenerator(SegmentAllocator allocator) {
        this.allocator = allocator;
        this.executor = Executors.newFixedThreadPool(2, new Factory());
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
        if (b.next != null) return;
        synchronized (b.lock) {
            if (b.current != expected || b.next != null || !expected.shouldPrefetch()) return;
            try { b.next = CompletableFuture.supplyAsync(() -> allocator.allocate(tag), executor); }
            catch (RejectedExecutionException e) { log.warn("ID segment prefetch rejected, bizTag={}", tag, e); }
        }
    }
    private void switchRange(String tag, Buffer b, SegmentAllocator.Range exhausted) {
        synchronized (b.lock) {
            if (b.current != exhausted) return;
            SegmentAllocator.Range replacement = null;
            if (b.next != null) try { replacement = b.next.join(); }
            catch (CompletionException | CancellationException e) { log.warn("ID segment prefetch failed, bizTag={}", tag, e); }
            if (replacement == null) replacement = allocator.allocate(tag);
            b.next = null; b.current = replacement;
        }
    }
    @PreDestroy public void shutdown() { executor.shutdownNow(); }
    private static final class Buffer { final Object lock = new Object(); volatile SegmentAllocator.Range current; volatile CompletableFuture<SegmentAllocator.Range> next; }
    private static final class Factory implements ThreadFactory { private final AtomicInteger seq = new AtomicInteger();
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "groupbuy-id-segment-prefetch-" + seq.incrementAndGet()); t.setDaemon(true); return t; } }
}
