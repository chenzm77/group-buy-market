package com.github.chenzm77.goods.infrastructure.util.segment;

import java.util.concurrent.CompletableFuture;

final class SegmentBuffer {
    final Object switchLock = new Object();
    volatile Segment current;
    volatile CompletableFuture<Segment> next;
    volatile long nextRetryAtNanos;
}
