package com.github.chenzm77.goods.infrastructure.cache;

import com.github.chenzm77.cache.RedisCacheEntries;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** GOODS_TEST_REDIS_URL 指向测试专用 Redis；每个用例使用独立的商品 key。 */
@EnabledIfEnvironmentVariable(named = "GOODS_TEST_REDIS_URL", matches = ".+")
class ProductDetailRedisIntegrationTest {
    private static RedissonClient redis;
    private final long spuId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    private final String key = "goods:product:" + spuId;
    private final ProductRepository repository = mock(ProductRepository.class);
    private RedisCacheEntries entries;
    private RedisProductDetailCache cache;

    @BeforeAll
    static void connect() {
        Config config = new Config();
        config.useSingleServer().setAddress(System.getenv("GOODS_TEST_REDIS_URL"));
        redis = Redisson.create(config);
    }

    @AfterAll
    static void disconnect() {
        redis.shutdown();
    }

    @BeforeEach
    void setUp() {
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        entries = spy(new RedisCacheEntries(redis));
        cache = new RedisProductDetailCache(entries, repository, transactions, 4);
    }

    @AfterEach
    void cleanKey() {
        cache.invalidate(spuId);
    }

    @Test
    void concurrentReadersShareOneSnapshotIncludingSkuAndSpecs() throws Exception {
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch followerSawMarker = new CountDownLatch(1);
        doAnswer(call -> {
            String value = (String) call.callRealMethod();
            if (value.startsWith("loading:") && !value.equals(call.getArgument(1))) {
                followerSawMarker.countDown();
            }
            return value;
        }).when(entries).readOrClaim(eq(key), anyString());
        Spu product = Spu.builder().id(spuId).status(1)
                .skus(List.of(Sku.builder().id(1L).status(1).price(9900L).build()))
                .specKeys(List.of(SpecKey.builder().specName("颜色")
                        .values(List.of(SpecValue.builder().specValue("红色").build())).build())).build();
        when(repository.findById(spuId)).thenAnswer(call -> {
            reading.countDown();
            assertTrue(followerSawMarker.await(2, TimeUnit.SECONDS));
            return product;
        });
        try (var readers = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = readers.submit(() -> cache.requireSpu(spuId));
            assertTrue(reading.await(2, TimeUnit.SECONDS));
            var second = readers.submit(() -> cache.requireSpu(spuId));
            assertEquals(product, first.get(2, TimeUnit.SECONDS));
            assertEquals(product, second.get(2, TimeUnit.SECONDS));
        }
        assertEquals(product, cache.requireSpu(spuId));
        verify(repository).findById(spuId);
    }

    @Test
    void invalidationWhileReadingPreventsOldPriceFromReappearing() throws Exception {
        CountDownLatch oldPriceRead = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        Spu oldProduct = Spu.builder().id(spuId).skus(List.of(Sku.builder().price(9900L).build())).build();
        Spu newProduct = Spu.builder().id(spuId).skus(List.of(Sku.builder().price(8900L).build())).build();
        when(repository.findById(spuId)).thenAnswer(call -> {
            oldPriceRead.countDown();
            assertTrue(resume.await(3, TimeUnit.SECONDS));
            return oldProduct;
        }).thenReturn(newProduct);
        try (var readers = Executors.newVirtualThreadPerTaskExecutor()) {
            var oldRequest = readers.submit(() -> cache.requireSpu(spuId));
            try {
                assertTrue(oldPriceRead.await(2, TimeUnit.SECONDS));
                cache.invalidate(spuId);
                assertEquals(newProduct, cache.requireSpu(spuId));
            } finally {
                resume.countDown();
            }
            assertEquals(oldProduct, oldRequest.get(2, TimeUnit.SECONDS));
        }
        assertEquals(newProduct, cache.requireSpu(spuId));
        verify(repository, times(2)).findById(spuId);
    }

    @Test
    void expiredOwnerCanNeitherFillNorReleaseNewOwnersMarker() {
        assertEquals("loading:A", entries.readOrClaim(key, "loading:A"));
        assertTrue(redis.getBucket(key).remainTimeToLive() > 0);
        redis.getBucket(key).expire(Duration.ZERO);
        assertEquals("loading:B", entries.readOrClaim(key, "loading:B"));
        entries.fillIfOwner(key, "loading:A", "stale", Duration.ofHours(1));
        entries.deleteIfEqual(key, "loading:A");
        assertEquals("loading:B", entries.readOrClaim(key, "loading:C"));
    }

    @Test
    void onlyConfirmedAbsenceIsCachedAndCreationClearsIt() {
        Spu product = Spu.builder().id(spuId).build();
        when(repository.findById(spuId)).thenThrow(new IllegalStateException("DB timeout"))
                .thenReturn(null, product);
        assertThrows(IllegalStateException.class, () -> cache.requireSpu(spuId));
        assertEquals("1001", assertThrows(AppException.class, () -> cache.requireSpu(spuId)).getCode());
        assertEquals("1001", assertThrows(AppException.class, () -> cache.requireSpu(spuId)).getCode());
        long negativeTtl = redis.getBucket(key).remainTimeToLive();
        assertTrue(negativeTtl > 0 && negativeTtl <= 30000);
        cache.invalidate(spuId);
        assertEquals(product, cache.requireSpu(spuId));
        verify(repository, times(3)).findById(spuId);
    }
}
