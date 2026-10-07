package com.github.chenzm77.user.infrastructure.util.segment;

import lombok.extern.slf4j.Slf4j;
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
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
public class SegmentIdGenerator {

    private final SegmentAllocator segmentAllocator;
    private final ExecutorService prefetchExecutor;

    private final ConcurrentMap<String, SegmentBuffer> buffers = new ConcurrentHashMap<>();

    public SegmentIdGenerator(SegmentAllocator segmentAllocator) {
        this(segmentAllocator, newPrefetchExecutor());
    }

    SegmentIdGenerator(SegmentAllocator segmentAllocator, ExecutorService prefetchExecutor) {
        this.segmentAllocator = segmentAllocator;
        this.prefetchExecutor = prefetchExecutor;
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
        if (buffer.next != null) {
            return;
        }
        synchronized (buffer.switchLock) {
            if (buffer.current != expectedCurrent || buffer.next != null || !expectedCurrent.shouldPrefetch()) {
                return;
            }
            try {
                buffer.next = CompletableFuture.supplyAsync(
                        () -> segmentAllocator.allocate(bizTag), prefetchExecutor);
            } catch (RejectedExecutionException exception) {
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