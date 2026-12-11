package com.github.chenzm77.refund.infrastructure.adapter.outbox;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.refund.infrastructure.adapter.repository.RefundOrderRepositoryImpl;
import com.github.chenzm77.refund.infrastructure.dao.mapper.RefundOrderMapper;
import com.github.chenzm77.refund.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.refund.infrastructure.util.segment.SegmentIdGenerator;

import com.alibaba.fastjson.JSON;
import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.app.acl.OrderProvider;
import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.app.service.RefundProcessingService;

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

@EnabledIfEnvironmentVariable(named = "REFUND_TEST_MYSQL_URL", matches = ".+")
class RefundLifecycleMySqlTest {
    private final AtomicLong ids = new AtomicLong(System.currentTimeMillis() * 1000);
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private RefundApplicationService app;
    private OrderProvider orders;

    @BeforeEach
    void setUp() throws Exception {
        var dataSource = new DriverManagerDataSource(System.getenv("REFUND_TEST_MYSQL_URL"),
                System.getenv().getOrDefault("REFUND_TEST_MYSQL_USER", "root"),
                System.getenv().getOrDefault("REFUND_TEST_MYSQL_PASSWORD", ""));
        jdbc = new JdbcTemplate(dataSource);
        assertEquals("REPEATABLE-READ", jdbc.queryForObject("SELECT @@transaction_isolation", String.class));
        new ResourceDatabasePopulator(new FileSystemResource("../docs/sql/v1.0/V100__refund_schema.sql"))
                .execute(dataSource);
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mybatis/mapper/RefundOrderMapper.xml"),
                new ClassPathResource("mybatis/mapper/MqOutboxMapper.xml"));
        var session = new SqlSessionTemplate(factory.getObject());
        var aggregateRepository = new RefundOrderRepositoryImpl();
        var idGenerator = mock(SegmentIdGenerator.class);
        when(idGenerator.nextId()).thenAnswer(ignored -> nextId());
        ReflectionTestUtils.setField(aggregateRepository, "refundOrderMapper", session.getMapper(RefundOrderMapper.class));
        ReflectionTestUtils.setField(aggregateRepository, "idGenerator", idGenerator);

        var outbox = new OutboxRepository();
        ReflectionTestUtils.setField(outbox, "mapper", session.getMapper(MqOutboxMapper.class));
        var writer = new OutboxWriter();
        ReflectionTestUtils.setField(writer, "repository", outbox);
        ReflectionTestUtils.setField(writer, "dispatcher", mock(OutboxDispatcher.class));
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        var processing = new RefundProcessingService(aggregateRepository, writer::publish);
        orders = mock(OrderProvider.class);
        app = new RefundApplicationService(aggregateRepository, orders, processing);
    }

    private long nextId() {
        return ids.incrementAndGet();
    }

    private int eventCount(long orderId, String tag) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM mq_outbox WHERE business_key=? AND tag=?",
                Integer.class, Long.toString(orderId), tag);
    }


    @Test
    void receivedReturnPersistsLogisticsAndInspectionAndEnqueuesOnePayment() {
        long orderId = nextId();
        var request = ApplyRefundCommandDTO.builder().orderId(orderId).reason("return").build();
        when(orders.getOwnedOrder(orderId, 9L)).thenReturn(new OrderProvider.OrderSnapshot(orderId, 9L, 900L, "RECEIVED"));
        var applied = tx.execute(status -> app.applyForRefundOrder(request, 9L));
        var original = tx.execute(status -> app.applyForRefundOrder(request, 9L));
        long refundId = applied.getRefundId();
        assertEquals(refundId, original.getRefundId());
        assertEquals(1, eventCount(orderId, "RefundApplied"));

        tx.executeWithoutResult(status -> app.approveRefund(new ApproveRefundCommandDTO(refundId, 1L), 8L));
        assertThrows(AppException.class, () -> tx.executeWithoutResult(status ->
                app.rejectRefund(new RejectRefundCommandDTO(refundId, 1L, "stale"), 8L)));
        tx.executeWithoutResult(status -> app.shipRefundGoods(
                ShipRefundGoodsCommandDTO.builder().refundId(refundId).version(2L)
                        .returnLogisticsCompany("carrier").returnLogisticsNo("R123").build(), 9L));
        tx.executeWithoutResult(status -> app.confirmReturnReceived(new ConfirmReturnReceivedDTO(refundId, 3L, false), 8L));

        RefundDTO refund = app.queryRefund(QueryRefundRequestDTO.builder().orderId(orderId).build(), 9L);
        assertEquals("REFUNDING", refund.getStatus());
        assertEquals("R123", refund.getReturnLogisticsNo());
        assertEquals(8L, refund.getInspectionUserId());
        assertFalse(refund.getRestock());
        assertEquals(1, eventCount(orderId, "RefundPayment"));
        var message = JSON.parseObject(jdbc.queryForObject("SELECT payload_json FROM mq_outbox WHERE business_key=? AND tag='RefundPayment'",
                String.class, Long.toString(orderId)));
        assertEquals(refund.getRefundNo(), message.getString("refundNo"));
        assertEquals(4L, message.getLong("refundVersion"));
        assertEquals(900L, message.getLong("refundAmount"));
    }


    @Test
    void concurrentApprovalAndRejectionKeepExactlyOneDecision() throws Exception {
        long orderId = nextId();
        when(orders.getOwnedOrder(orderId, 9L)).thenReturn(new OrderProvider.OrderSnapshot(orderId, 9L, 900L, "ARRIVED"));
        var request = ApplyRefundCommandDTO.builder().orderId(orderId).build();
        Long refundId = tx.execute(status -> app.applyForRefundOrder(request, 9L)).getRefundId();
        var start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Boolean> approval = pool.submit(() -> attempt(start,
                    () -> app.approveRefund(new ApproveRefundCommandDTO(refundId, 1L), 8L)));
            Future<Boolean> rejection = pool.submit(() -> attempt(start,
                    () -> app.rejectRefund(new RejectRefundCommandDTO(refundId, 1L, "拒绝"), 11L)));
            start.countDown();
            assertNotEquals(approval.get(10, TimeUnit.SECONDS), rejection.get(10, TimeUnit.SECONDS));
        }
        assertEquals(1, eventCount(orderId, "RefundApproved") + eventCount(orderId, "RefundRejected"));
    }

    private boolean attempt(CountDownLatch start, Runnable operation) throws InterruptedException {
        start.await();
        try {
            tx.executeWithoutResult(status -> operation.run());
            return true;
        } catch (AppException conflict) {
            assertEquals("5002", conflict.getCode());
            return false;
        }
    }
}
