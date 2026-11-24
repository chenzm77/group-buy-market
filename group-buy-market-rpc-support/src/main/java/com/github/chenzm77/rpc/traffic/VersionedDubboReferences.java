package com.github.chenzm77.rpc.traffic;

import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.rpc.model.ModuleModel;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/** 一份 Java 契约可调用多个兼容发布版，每个目标版本复用自己的强类型 Dubbo 引用。 */
public final class VersionedDubboReferences implements AutoCloseable {

    private record ReferenceKey(String serviceName, Class<?> contract, String version, ReferenceOptions options) {}

    private final RpcTrafficRouter router;
    private final ModuleModel module;
    private final ConcurrentHashMap<ReferenceKey, ReferenceConfig<?>> references = new ConcurrentHashMap<>();
    private final ReentrantReadWriteLock lifecycle = new ReentrantReadWriteLock();
    private boolean closed;

    VersionedDubboReferences(RpcTrafficRouter router, ModuleModel module) {
        this.router = router;
        this.module = module;
    }

    /** 装配时固定契约。调用 get() 时才按本次请求选版。 */
    public <T> Supplier<T> bind(String serviceName, String baselineVersion, Class<T> contract) {
        return bind(serviceName, baselineVersion, contract, ReferenceOptions.DEFAULTS);
    }

    public <T> Supplier<T> bind(String serviceName, String baselineVersion, Class<T> contract, ReferenceOptions options) {
        TrafficPolicy.version(serviceName, baselineVersion);
        if (!contract.isInterface()) {
            throw new IllegalArgumentException("Dubbo 契约必须是接口: " + contract.getName());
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
            return references.computeIfAbsent(key, this::openReference).get();
        } finally {
            lifecycle.readLock().unlock();
        }
    }

    private ReferenceConfig<?> openReference(ReferenceKey key) {
        ReferenceConfig<?> reference = new ReferenceConfig<>(module);
        reference.setInterface(key.contract());
        reference.setVersion(key.version());
        reference.setProvidedBy(key.serviceName());
        key.options().applyTo(reference);
        try {
            reference.get();
            return reference;
        } catch (RuntimeException | Error failure) {
            reference.destroy();
            throw failure;
        }
    }

    @Override
    public void close() {
        lifecycle.writeLock().lock();
        try {
            closed = true;
            references.values().forEach(ReferenceConfig::destroy);
            references.clear();
        } finally {
            lifecycle.writeLock().unlock();
        }
    }
}
