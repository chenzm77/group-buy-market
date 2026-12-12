package com.github.chenzm77.inventory.trigger.persistence;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.api.dto.SetSkuStockCommandDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO;
import com.github.chenzm77.inventory.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.app.integration.inbound.command.MarkOrderInventorySoldCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.ReverseOrderInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.app.service.InventoryReservationTransactions;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.stock.service.StockDomainService;
import com.github.chenzm77.inventory.infrastructure.adapter.repository.ActivityQuotaRepositoryImpl;
import com.github.chenzm77.inventory.infrastructure.adapter.repository.OrderInventoryItemRepositoryImpl;
import com.github.chenzm77.inventory.infrastructure.adapter.repository.OrderInventoryRepositoryImpl;
import com.github.chenzm77.inventory.infrastructure.adapter.repository.StockRepositoryImpl;
import com.github.chenzm77.inventory.infrastructure.dao.mapper.StockMapper;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** 用独立 MySQL 测试库运行真实的 Mapper、事务和并发调用。 */
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_JDBC_URL", matches = ".+")
@SpringJUnitConfig(InventoryReservationMySqlTest.Database.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryReservationMySqlTest {
    @TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = StockMapper.class)
    @Import({InventoryApplicationService.class, InventoryReservationTransactions.class, StockDomainService.class,
            OrderInventoryRepositoryImpl.class,
            OrderInventoryItemRepositoryImpl.class, StockRepositoryImpl.class, ActivityQuotaRepositoryImpl.class})
    static class Database {
        @Bean
        OrderCreationDecisionProvider orderCreationDecisionProvider() {
            return orderId -> new OrderCreationDecisionProvider.OrderCreationDecision(false, null, null, null);
        }

        @Bean
        DataSource dataSource() {
            return new DriverManagerDataSource(System.getenv("INVENTORY_TEST_JDBC_URL"),
                    System.getenv("INVENTORY_TEST_DB_USER"), System.getenv("INVENTORY_TEST_DB_PASSWORD"));
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        SqlSessionFactory sqlSessionFactory(DataSource dataSource) throws Exception {
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver()
                    .getResources("classpath:mybatis/mapper/*Mapper.xml"));
            return factory.getObject();
        }
    }

    @Autowired private InventoryApplicationService inventory;
    @Autowired private StockDomainService stockDomainService;
    @Autowired private OrderInventoryRepository reservations;
    @Autowired private ActivityQuotaRepository quotas;
    @Autowired private DataSource dataSource;
    private JdbcTemplate sql;

    @BeforeAll
    void initialize() {
        sql = new JdbcTemplate(dataSource);
        assertEquals("REPEATABLE-READ", sql.queryForObject("SELECT @@transaction_isolation", String.class));
        new ResourceDatabasePopulator(new FileSystemResource("../docs/sql/v1.0/V100__inventory_schema.sql"))
                .execute(dataSource);
    }

    @Test
    void duplicateTryFreezesEachSkuAndQuotaOnce() throws Exception {
        long id = freshId();
        inventory.setSkuStock(new SetSkuStockCommandDTO(id, 10));
        inventory.setSkuStock(new SetSkuStockCommandDTO(id + 1, 10));
        inventory.initializeActivityQuotas(id, Map.of(id, 5, id + 1, 5));
        var request = request(id, item(id + 1, 3), item(id, 2));
        Runnable tryOrder = () -> assertEquals("RESERVED", inventory.tryReserveOrderInventory(request).getStatus());
        race(tryOrder, tryOrder, tryOrder, tryOrder);
        // 重试时同一 SKU 拆成两行，仍应命中原预留。
        assertEquals("RESERVED", inventory.tryReserveOrderInventory(
                request(id, item(id, 1), item(id + 1, 3), item(id, 1))).getStatus());
        assertCounts(id, id, 8, 2, 0, 3, 2, 0);
        assertCounts(id + 1, id, 7, 3, 0, 2, 3, 0);
        assertEquals(List.of(2, 3), sql.queryForList(
                "SELECT quantity FROM t_order_inventory_item WHERE order_id = ? ORDER BY sku_id", Integer.class, id));
        assertThrows(AppException.class, () -> inventory.tryReserveOrderInventory(request(id, item(id, 1))));

        inventory.confirmOrderCreation(OrderCreationCommittedEventMessage.builder().orderId(id).build());
        var sold = MarkOrderInventorySoldCommandMessage.builder().orderId(id).build();
        var refund = ReverseOrderInventoryCommandMessage.builder().restock(true).orderId(id).refundNo("refund-" + id).build();
        race(() -> inventory.markOrderInventorySold(sold), () -> inventory.reverseOrderInventory(refund));
        inventory.markOrderInventorySold(sold);
        inventory.reverseOrderInventory(refund);
        assertThrows(AppException.class, () -> inventory.reverseOrderInventory(
                ReverseOrderInventoryCommandMessage.builder().restock(true).orderId(id).refundNo("another-refund").build()));
        assertEquals("REFUNDED", reservations.findByOrderId(id).getStatus());
        assertCounts(id, id, 10, 0, 0, 5, 0, 0);
        assertCounts(id + 1, id, 10, 0, 0, 5, 0, 0);
    }

    @Test
    void damagedReturnDoesNotIncreaseAvailableStockEvenWhenSoldMessageArrivesLate() {
        long id = freshId();
        inventory.setSkuStock(new SetSkuStockCommandDTO(id, 10));
        inventory.initializeActivityQuotas(id, Map.of(id, 5));
        inventory.tryReserveOrderInventory(request(id, item(id, 2)));
        var refund = ReverseOrderInventoryCommandMessage.builder().restock(false).orderId(id).refundNo("damaged-" + id).build();
        inventory.reverseOrderInventory(refund);
        inventory.markOrderInventorySold(MarkOrderInventorySoldCommandMessage.builder().orderId(id).build());
        inventory.reverseOrderInventory(refund);

        assertCounts(id, id, 8, 0, 0, 5, 0, 0);
        assertEquals(2, sql.queryForObject("SELECT unavailable_stock FROM t_sku_stock WHERE sku_id=?", Integer.class, id));
        inventory.setSkuStock(new SetSkuStockCommandDTO(id, 12));
        assertCounts(id, id, 10, 0, 0, 5, 0, 0);
        assertThrows(AppException.class, () -> inventory.setSkuStock(new SetSkuStockCommandDTO(id, 1)));
    }

    @Test
    void racingCancelAndTryLeavesACancelledReservationAndNoFrozenUnits() throws Exception {
        long id = freshId();
        inventory.setSkuStock(new SetSkuStockCommandDTO(id, 10));
        inventory.initializeActivityQuotas(id, Map.of(id, 5));
        var request = request(id, item(id, 2));
        var cancel = OrderCreationAbortedEventMessage.builder().orderId(id).build();
        race(() -> inventory.cancelOrderCreation(cancel), () -> {
            try {
                inventory.tryReserveOrderInventory(request);
            } catch (AppException rejected) {
                assertEquals(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(), rejected.getCode());
            }
        });
        inventory.cancelOrderCreation(cancel);
        assertThrows(AppException.class, () -> inventory.tryReserveOrderInventory(request));
        assertEquals("CREATION_CANCELLED", reservations.findByOrderId(id).getStatus());
        assertCounts(id, id, 10, 0, 0, 5, 0, 0);
    }

    @Test
    void insufficientSecondQuotaRollsBackTheWholeReservation() {
        long id = freshId();
        inventory.setSkuStock(new SetSkuStockCommandDTO(id, 10));
        inventory.setSkuStock(new SetSkuStockCommandDTO(id + 1, 10));
        inventory.initializeActivityQuotas(id, Map.of(id, 5, id + 1, 1));
        var request = request(id, item(id, 2), item(id + 1, 2));
        assertEquals(ResponseCode.QUOTA_INSUFFICIENT.getCode(),
                assertThrows(AppException.class, () -> inventory.tryReserveOrderInventory(request)).getCode());
        assertNull(reservations.findByOrderId(id));
        assertCounts(id, id, 10, 0, 0, 5, 0, 0);
        assertCounts(id + 1, id, 10, 0, 0, 1, 0, 0);
    }

    @Test
    void reconciliationPagesPastReservationsCreatedInTheSameSecond() {
        long id = freshId();
        for (long orderId : List.of(id, id + 1)) {
            sql.update("INSERT INTO t_order_inventory (order_id,status,create_time,update_time) VALUES (?,'RESERVED',1,1)", orderId);
        }
        var next = reservations.findReservedForReconcile(2, 1L, id, 1);
        assertEquals(id + 1, next.getFirst().getOrderId());
    }

    private void assertCounts(long skuId, long activityId, int available, int locked, int sold,
                              int quotaAvailable, int quotaLocked, int quotaUsed) {
        var stock = stockDomainService.getStock(skuId);
        var quota = quotas.findByActivityIdAndSkuId(activityId, skuId);
        assertEquals(List.of(available, locked, sold, quotaAvailable, quotaLocked, quotaUsed),
                List.of(stock.getAvailableStock(), stock.getLockedStock(), stock.getSoldStock(),
                        quota.getAvailableQuota(), quota.getLockedQuota(), quota.getUsedQuota()));
    }

    private long freshId() {
        return ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE - 2);
    }

    private TryReserveOrderInventoryRequestDTO request(long id, TryReserveOrderInventoryItemDTO... items) {
        return TryReserveOrderInventoryRequestDTO.builder()
                .orderId(id).spuId(id).activityId(id).items(List.of(items)).build();
    }

    private TryReserveOrderInventoryItemDTO item(long id, int quantity) {
        return TryReserveOrderInventoryItemDTO.builder().skuId(id).quantity(quantity).build();
    }

    private void race(Runnable... calls) throws Exception {
        try (var workers = Executors.newFixedThreadPool(calls.length)) {
            var ready = new CountDownLatch(calls.length);
            var start = new CountDownLatch(1);
            var results = Arrays.stream(calls).map(call -> workers.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("并发任务未启动");
                call.run();
                return null;
            })).toList();
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> result : results) result.get(30, TimeUnit.SECONDS);
        }
    }
}
