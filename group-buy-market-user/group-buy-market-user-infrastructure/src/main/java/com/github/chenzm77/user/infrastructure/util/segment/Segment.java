package com.github.chenzm77.user.infrastructure.util.segment;

import java.util.concurrent.atomic.AtomicLong;

final class Segment {

    static final long EXHAUSTED = -1L;
    private static final long PREFETCH_REMAINING_PERCENT = 20L;

    private final AtomicLong cursor;
    private final long maxId;
    private final long prefetchThreshold;

    Segment(long startId, long maxId) {
        if (startId <= 0 || startId > maxId) {
            throw new IllegalArgumentException("invalid segment range");
        }
        this.cursor = new AtomicLong(startId);
        this.maxId = maxId;
        long capacity = maxId - startId + 1;
        this.prefetchThreshold = Math.max(1L, capacity * PREFETCH_REMAINING_PERCENT / 100L);
    }

    long nextId() {
        while (true) {
            long candidate = cursor.get();
            if (candidate > maxId) {
                return EXHAUSTED;
            }
            if (cursor.compareAndSet(candidate, candidate + 1)) {
                return candidate;
            }
        }
    }

    boolean shouldPrefetch() {
        long nextId = cursor.get();
        return nextId <= maxId && maxId - nextId + 1 <= prefetchThreshold;
    }
}