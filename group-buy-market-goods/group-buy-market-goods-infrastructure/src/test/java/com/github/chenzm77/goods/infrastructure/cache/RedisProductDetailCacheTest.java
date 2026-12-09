package com.github.chenzm77.goods.infrastructure.cache;

import com.github.chenzm77.cache.RedisCacheEntries;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.repository.ProductRepository;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.redisson.client.RedisConnectionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RedisProductDetailCacheTest {
    private final RedisCacheEntries entries = mock(RedisCacheEntries.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final RedisProductDetailCache cache = new RedisProductDetailCache(entries, products, transactions, 1);

    @Test
    void redisOutageAllowsOnlyBoundedDatabaseReadsInAFreshSnapshot() throws Exception {
        when(entries.readOrClaim(anyString(), anyString())).thenThrow(new RedisConnectionException("offline"));
        when(transactions.getTransaction(any())).thenAnswer(call -> {
            TransactionDefinition tx = call.getArgument(0);
            assertTrue(tx.isReadOnly());
            assertEquals(TransactionDefinition.ISOLATION_REPEATABLE_READ, tx.getIsolationLevel());
            assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW, tx.getPropagationBehavior());
            return new SimpleTransactionStatus();
        });
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        when(products.findById(1L)).thenAnswer(call -> {
            entered.countDown();
            assertTrue(finish.await(2, TimeUnit.SECONDS));
            return Spu.builder().id(1L).build();
        });
        try (var requests = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = requests.submit(() -> cache.requireSpu(1L));
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                assertEquals("3003", assertThrows(AppException.class, () -> cache.requireSpu(2L)).getCode());
                verify(products, never()).findById(2L);
            } finally {
                finish.countDown();
            }
            assertEquals(1L, first.get(2, TimeUnit.SECONDS).getId());
        }
    }

    @Test
    void waitersTimeOutWithoutStartingAnotherDatabaseRead() {
        when(entries.readOrClaim(anyString(), anyString())).thenReturn("loading:other-request");
        assertEquals("3003", assertThrows(AppException.class, () -> cache.requireSpu(1L)).getCode());
        verifyNoInteractions(products);
    }
}
