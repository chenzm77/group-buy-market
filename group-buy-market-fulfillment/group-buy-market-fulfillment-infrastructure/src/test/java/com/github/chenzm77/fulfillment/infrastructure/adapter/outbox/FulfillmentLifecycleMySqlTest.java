package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.fulfillment.infrastructure.adapter.repository.FulfillmentOrderRepositoryImpl;
import com.github.chenzm77.fulfillment.infrastructure.dao.mapper.FulfillmentOrderMapper;
import com.github.chenzm77.fulfillment.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.fulfillment.infrastructure.util.segment.SegmentIdGenerator;

import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.CancelFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.CreateFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "FULFILLMENT_TEST_MYSQL_URL", matches = ".+")
class FulfillmentLifecycleMySqlTest {
    private final AtomicLong ids = new AtomicLong(System.currentTimeMillis() * 1000);
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private FulfillmentApplicationService app;

    @BeforeEach
    void setUp() throws Exception {
        var dataSource = new DriverManagerDataSource(System.getenv("FULFILLMENT_TEST_MYSQL_URL"),
                System.getenv().getOrDefault("FULFILLMENT_TEST_MYSQL_USER", "root"),
                System.getenv().getOrDefault("FULFILLMENT_TEST_MYSQL_PASSWORD", ""));
        jdbc = new JdbcTemplate(dataSource);
        assertEquals("REPEATABLE-READ", jdbc.queryForObject("SELECT @@transaction_isolation", String.class));
        new ResourceDatabasePopulator(new FileSystemResource("../docs/sql/v1.0/V100__fulfillment_schema.sql"))
                .execute(dataSource);
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mybatis/mapper/FulfillmentOrderMapper.xml"),
                new ClassPathResource("mybatis/mapper/MqOutboxMapper.xml"));
        var session = new SqlSessionTemplate(factory.getObject());
        var aggregateRepository = new FulfillmentOrderRepositoryImpl();
        var idGenerator = mock(SegmentIdGenerator.class);
        when(idGenerator.nextId()).thenAnswer(ignored -> nextId());
        ReflectionTestUtils.setField(aggregateRepository, "fulfillmentOrderMapper", session.getMapper(FulfillmentOrderMapper.class));
        ReflectionTestUtils.setField(aggregateRepository, "idGenerator", idGenerator);

        var outbox = new OutboxRepository();
        ReflectionTestUtils.setField(outbox, "mapper", session.getMapper(MqOutboxMapper.class));
        var writer = new OutboxWriter();
        ReflectionTestUtils.setField(writer, "repository", outbox);
        ReflectionTestUtils.setField(writer, "dispatcher", mock(OutboxDispatcher.class));
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        app = new FulfillmentApplicationService(aggregateRepository, writer::publish);
    }

    private long nextId() {
        return ids.incrementAndGet();
    }

    private int eventCount(long orderId, String tag) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM mq_outbox WHERE business_key=? AND tag=?",
                Integer.class, Long.toString(orderId), tag);
    }


    @Test
    void cancelBeforeCreatePreventsLateCreateAndPublishesOnlyOneResult() {
        long orderId = nextId();
        var cancel = new CancelFulfillmentCommandMessage(orderId, 9L, "R" + orderId, 1);
        tx.executeWithoutResult(status -> app.cancelFulfillment(cancel));
        tx.executeWithoutResult(status -> app.createFulfillment(create(orderId)));
        tx.executeWithoutResult(status -> app.cancelFulfillment(cancel));

        assertEquals("CANCELED", query(orderId).getStatus());
        assertEquals(1, eventCount(orderId, "FulfillmentCanceled"));
        assertThrows(AppException.class, () -> tx.executeWithoutResult(status -> app.shipFulfillment(ship(orderId))));
        assertEquals(0, eventCount(orderId, "FulfillmentShipped"));
    }

    @Test
    void shipAndCancelCompeteForOneRowAndCannotBothSucceed() throws Exception {
        long orderId = nextId();
        tx.executeWithoutResult(status -> app.createFulfillment(create(orderId)));
        var start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?> shipping = pool.submit(() -> {
                start.await();
                try {
                    tx.executeWithoutResult(status -> app.shipFulfillment(ship(orderId)));
                } catch (AppException conflict) {
                    assertEquals("4002", conflict.getCode());
                }
                return null;
            });
            Future<?> canceling = pool.submit(() -> {
                start.await();
                tx.executeWithoutResult(status -> app.cancelFulfillment(
                        new CancelFulfillmentCommandMessage(orderId, 9L, "R" + orderId, 1)));
                return null;
            });
            start.countDown();
            shipping.get(10, TimeUnit.SECONDS);
            canceling.get(10, TimeUnit.SECONDS);
        }
        boolean shipped = "SHIPPED".equals(query(orderId).getStatus());
        assertEquals(shipped ? 1 : 0, eventCount(orderId, "FulfillmentShipped"));
        assertEquals(shipped ? 1 : 0, eventCount(orderId, "FulfillmentCancelRejected"));
        assertEquals(shipped ? 0 : 1, eventCount(orderId, "FulfillmentCanceled"));
    }

    @Test
    void onlyOwnerCanConfirmReceiptAndRetryDoesNotDuplicateEvent() {
        long orderId = nextId();
        tx.executeWithoutResult(status -> app.createFulfillment(create(orderId)));
        tx.executeWithoutResult(status -> app.shipFulfillment(ship(orderId)));
        tx.executeWithoutResult(status -> app.arriveFulfillment(new ArriveFulfillmentCommandDTO(orderId)));
        var receive = new ReceiveFulfillmentCommandDTO(orderId);
        assertThrows(AppException.class, () -> tx.executeWithoutResult(status -> app.receiveFulfillment(receive, 10L)));
        assertEquals("ARRIVED", query(orderId).getStatus());
        tx.executeWithoutResult(status -> app.receiveFulfillment(receive, 9L));
        tx.executeWithoutResult(status -> app.receiveFulfillment(receive, 9L));
        var result = query(orderId);
        assertEquals("RECEIVED", result.getStatus());
        assertEquals("street", result.getAddressSnapshot().getDetailAddress());
        assertEquals(2, result.getItems().getFirst().getQuantity());
        assertEquals(1, eventCount(orderId, "FulfillmentReceived"));
    }

    private FulfillmentDTO query(long orderId) {
        return app.queryFulfillment(new QueryFulfillmentRequestDTO(orderId));
    }

    private ShipFulfillmentCommandDTO ship(long orderId) {
        return ShipFulfillmentCommandDTO.builder().orderId(orderId).logisticsCompany("company").logisticsNo("S1").build();
    }

    private CreateFulfillmentCommandMessage create(long orderId) {
        return new CreateFulfillmentCommandMessage(orderId, 9L,
                new CreateFulfillmentCommandMessage.Address("name", "13800000000", "p", "c", "d", "street"),
                List.of(new CreateFulfillmentCommandMessage.Item(10L, 2)));
    }

}
