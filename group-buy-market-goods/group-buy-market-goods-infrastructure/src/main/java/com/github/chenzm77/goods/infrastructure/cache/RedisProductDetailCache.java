package com.github.chenzm77.goods.infrastructure.cache;

import com.github.chenzm77.cache.RedisCacheEntries;
import com.github.chenzm77.cache.RedisSnapshotCache;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.app.port.ProductDetailCache;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Import(RedisCacheEntries.class)
public class RedisProductDetailCache implements ProductDetailCache {
    private final RedisSnapshotCache<Spu> cache;
    private final ProductRepository products;
    private final TransactionTemplate snapshot;

    RedisProductDetailCache(RedisCacheEntries entries, ProductRepository products, PlatformTransactionManager transactions,
                            @Value("${goods.product-cache.max-concurrent-loads:4}") int maxConcurrentLoads) {
        this.products = products;
        this.cache = new RedisSnapshotCache<>(entries, Spu.class, maxConcurrentLoads,
                () -> failure(ResponseCode.PRODUCT_DETAIL_BUSY), product -> product == null ? Duration.ofSeconds(30)
                        : Duration.ofSeconds(3600 + ThreadLocalRandom.current().nextInt(301)));
        this.snapshot = new TransactionTemplate(transactions);
        snapshot.setReadOnly(true);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setTimeout(2);
    }

    @Override
    public Spu requireSpu(long spuId) {
        Spu product = cache.read(key(spuId), () -> snapshot.execute(status -> products.findById(spuId)));
        if (product == null) throw failure(ResponseCode.SPU_NOT_FOUND);
        return product;
    }

    private AppException failure(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }

    @Override
    public void invalidate(long spuId) {
        cache.invalidate(key(spuId));
    }

    private String key(long spuId) {
        return "goods:product:" + spuId;
    }
}
