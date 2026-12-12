package com.github.chenzm77.common.outbox;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 即时投递只是加速路径。队列满或服务停止时，保留数据库中的 PENDING 供扫描补发。 */
public final class OutboxExecutor implements AutoCloseable {
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(
            4, 4, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(256),
            Thread.ofPlatform().daemon().name("outbox-send-", 1).factory(),
            new ThreadPoolExecutor.DiscardPolicy());

    public void submit(Runnable delivery) {
        workers.execute(delivery);
    }

    @Override
    public void close() {
        workers.shutdown();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) workers.shutdownNow();
        } catch (InterruptedException interrupted) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
