package com.github.chenzm77.goods.infrastructure.cache;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.app.port.ProductDetailCache;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.redisson.client.RedisException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
public class RedisProductDetailCache implements ProductDetailCache {
    private static final String LOADING = "loading:";
    private static final Duration WAIT_LIMIT = Duration.ofMillis(400);
    private static final JsonMapper JSON = JsonMapper.builder()
            .visibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
            .visibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final ProductCacheEntries entries;
    private final ProductRepository products;
    private final TransactionTemplate snapshot;
    private final Semaphore databaseSlots;

    RedisProductDetailCache(ProductCacheEntries entries, ProductRepository products, PlatformTransactionManager transactions,
                            @Value("${goods.product-cache.max-concurrent-loads:4}") int maxConcurrentLoads) {
        if (maxConcurrentLoads < 1) {
            throw new IllegalArgumentException("max-concurrent-loads 必须大于零");
        }
        this.entries = entries;
        this.products = products;
        this.databaseSlots = new Semaphore(maxConcurrentLoads);
        this.snapshot = new TransactionTemplate(transactions);
        snapshot.setReadOnly(true);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setTimeout(2);
    }

    @Override
    public Spu requireSpu(long spuId) {
        String key = key(spuId);
        String marker = LOADING + UUID.randomUUID();
        long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
        do {
            String value;
            try {
                value = entries.readOrClaim(key, marker);
            } catch (RedisException unavailable) {
                // Redis 故障时与正常回填共享回源配额，避免详情流量耗尽数据库连接。
                log.debug("商品缓存读取失败，限流回源 spuId={}", spuId, unavailable);
                return requireFound(loadSnapshot(spuId));
            }
            if (marker.equals(value)) {
                return requireFound(loadAndFill(spuId, key, marker));
            }
            if (!value.startsWith(LOADING)) {
                try {
                    return requireFound(JSON.readValue(value, Spu.class));
                } catch (JsonProcessingException malformed) {
                    log.warn("商品缓存内容无效 spuId={}", spuId);
                    discardIfUnchanged(key, value);
                }
            }
            try {
                long backoff = TimeUnit.MILLISECONDS.toNanos(ThreadLocalRandom.current().nextLong(15, 35));
                TimeUnit.NANOSECONDS.sleep(Math.min(backoff, deadline - System.nanoTime()));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw busy();
            }
        } while (System.nanoTime() < deadline);
        throw busy();
    }

    private Spu loadAndFill(long spuId, String key, String marker) {
        Spu product;
        try {
            product = loadSnapshot(spuId);
        } catch (RuntimeException failure) {
            discardIfUnchanged(key, marker);
            throw failure;
        }
        try {
            Duration ttl = product == null ? Duration.ofSeconds(30)
                    : Duration.ofSeconds(3600 + ThreadLocalRandom.current().nextInt(301));
            entries.fillIfOwner(key, marker, JSON.writeValueAsString(product), ttl);
        } catch (JsonProcessingException encodingFailure) {
            discardIfUnchanged(key, marker);
            log.warn("商品缓存编码失败 spuId={}", spuId, encodingFailure);
        } catch (RedisException unavailable) {
            // MySQL 的读取已成功，本次请求仍能使用结果；加载标记会自行到期。
            log.debug("商品缓存回填失败 spuId={}", spuId, unavailable);
        }
        return product;
    }

    private Spu loadSnapshot(long spuId) {
        if (!databaseSlots.tryAcquire()) {
            throw busy();
        }
        try {
            // 获得回填资格后才开启快照，SPU、SKU 和规格的多条 SELECT 读取同一版数据。
            return snapshot.execute(status -> products.findById(spuId));
        } finally {
            databaseSlots.release();
        }
    }

    private void discardIfUnchanged(String key, String expected) {
        try {
            entries.deleteIfEqual(key, expected);
        } catch (RedisException unavailable) {
            log.debug("商品缓存清理失败 key={}", key, unavailable);
        }
    }

    private Spu requireFound(Spu product) {
        if (product == null) {
            ResponseCode missing = ResponseCode.SPU_NOT_FOUND;
            throw new AppException(missing.getCode(), missing.getInfo(), missing.getCategory());
        }
        return product;
    }

    private AppException busy() {
        ResponseCode busy = ResponseCode.PRODUCT_DETAIL_BUSY;
        return new AppException(busy.getCode(), busy.getInfo(), busy.getCategory());
    }

    @Override
    public void invalidate(long spuId) {
        entries.invalidate(key(spuId));
    }

    private String key(long spuId) {
        return "goods:product:" + spuId;
    }
}
