package com.github.chenzm77.rpc.traffic;

import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.rpc.model.ModuleModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/** 一份 Java 契约可调用多个兼容发布版，每个目标版本复用自己的强类型 Dubbo 引用。 */
public final class VersionedDubboReferences implements AutoCloseable {

    private record ReferenceKey(String serviceName, Class<?> contract, String version, ReferenceOptions options) {}

    private final RpcTrafficRouter router;
    private final ModuleModel module;
    private static final Logger log = LoggerFactory.getLogger(VersionedDubboReferences.class);
    private static final long GRACE_NANOS = TimeUnit.MINUTES.toNanos(5);

    private static final class CachedReference {
        final ReferenceConfig<?> reference;
        volatile Long retiredAt;

        CachedReference(ReferenceConfig<?> reference) {
            this.reference = reference;
        }
    }

    private final ConcurrentHashMap<String, String> baselines = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ReferenceKey, CachedReference> references = new ConcurrentHashMap<>();
    private final ScheduledExecutorService maintenance = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("dubbo-reference-retirement").factory());
    private final ReentrantReadWriteLock lifecycle = new ReentrantReadWriteLock();
    private boolean closed;

    VersionedDubboReferences(RpcTrafficRouter router, ModuleModel module) {
        this.router = router;
        this.module = module;
        maintenance.scheduleWithFixedDelay(() -> retireUnused(System.nanoTime()), 1, 1, TimeUnit.MINUTES);
    }

    /** 装配时固定契约。调用 get() 时按本次请求选版，返回的代理限当次调用使用，不可长期缓存。 */
    public <T> Supplier<T> bind(String serviceName, String baselineVersion, Class<T> contract) {
        return bind(serviceName, baselineVersion, contract, ReferenceOptions.DEFAULTS);
    }

    public <T> Supplier<T> bind(String serviceName, String baselineVersion, Class<T> contract, ReferenceOptions options) {
        TrafficPolicy.version(serviceName, baselineVersion);
        if (!contract.isInterface()) {
            throw new IllegalArgumentException("Dubbo 契约必须是接口: " + contract.getName());
        }
        String previous = baselines.putIfAbsent(serviceName, baselineVersion);
        if (previous != null && !previous.equals(baselineVersion)) {
            throw new IllegalArgumentException("同一下游服务配置了不同的基线版本: " + serviceName);
        }
        return () -> {
            String version = router.selectVersion(serviceName, baselineVersion);
            return contract.cast(reference(new ReferenceKey(serviceName, contract, version, options)));
        };
    }

    private Object reference(ReferenceKey key) {
        lifecycle.readLock().lock();
        try {
            if (closed) {
                throw new IllegalStateException("Dubbo 引用已关闭");
            }
            var cached = references.computeIfAbsent(key, this::openReference);
            cached.retiredAt = null;
            return cached.reference.get();
        } finally {
            lifecycle.readLock().unlock();
        }
    }

    private CachedReference openReference(ReferenceKey key) {
        ReferenceConfig<?> reference = new ReferenceConfig<>(module);
        reference.setInterface(key.contract());
        reference.setVersion(key.version());
        reference.setProvidedBy(key.serviceName());
        key.options().applyTo(reference);
        try {
            reference.get();
            return new CachedReference(reference);
        } catch (RuntimeException | Error failure) {
            reference.destroy();
            throw failure;
        }
    }

    // 代理从 Supplier 交给调用方后可能仍在使用。只在移出策略且连续闲置远超调用超时后释放。
    void retireUnused(long now) {
        if (!lifecycle.writeLock().tryLock()) return;
        try {
            references.forEach((key, cached) -> {
                if (router.selects(key.serviceName(), key.version(), baselines.get(key.serviceName()))) {
                    cached.retiredAt = null;
                } else if (cached.retiredAt == null) {
                    cached.retiredAt = now;
                } else if (now - cached.retiredAt >= GRACE_NANOS) {
                    try {
                        cached.reference.destroy();
                        references.remove(key, cached);
                    } catch (RuntimeException error) {
                        log.warn("释放旧版 Dubbo 引用失败 {}", key, error);
                    }
                }
            });
        } finally {
            lifecycle.writeLock().unlock();
        }
    }

    @Override
    public void close() {
        lifecycle.writeLock().lock();
        try {
            closed = true;
            maintenance.shutdownNow();
            references.values().forEach(cached -> cached.reference.destroy());
            references.clear();
        } finally {
            lifecycle.writeLock().unlock();
        }
    }
}
