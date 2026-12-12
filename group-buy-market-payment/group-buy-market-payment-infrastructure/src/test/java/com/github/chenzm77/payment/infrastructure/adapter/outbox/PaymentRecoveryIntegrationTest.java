package com.github.chenzm77.payment.infrastructure.adapter.outbox;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.api.dto.AlipayNotifyCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.PaymentDecisionDTO;
import com.github.chenzm77.payment.api.dto.RetryReviewedRefundDTO;
import com.github.chenzm77.payment.app.acl.OrderProvider;
import com.github.chenzm77.payment.app.acl.PayChannelProvider;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.*;
import com.github.chenzm77.payment.app.integration.inbound.command.RefundPaymentCommandMessage;
import com.github.chenzm77.payment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.payment.app.service.*;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.infrastructure.adapter.repository.PaymentOrderRepositoryImpl;
import com.github.chenzm77.payment.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.payment.infrastructure.dao.mapper.PaymentOrderMapper;
import com.github.chenzm77.payment.infrastructure.util.segment.SegmentIdGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentRecoveryIntegrationTest {

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @Import({PaymentOrderRepositoryImpl.class, PaymentApplicationService.class, PaymentTransactions.class,
            PaymentReconciliationService.class, PaymentRefundApplicationService.class, OutboxRepository.class})
    static class Config {
        @Bean DataSource dataSource() throws Exception {
            String url = System.getenv("PAYMENT_TEST_MYSQL_URL");
            boolean mysql = url != null;
            if (mysql && !url.split("\\?", 2)[0].endsWith("/payment_recovery_test")) {
                throw new IllegalArgumentException("PAYMENT_TEST_MYSQL_URL 必须指向独立的 payment_recovery_test 库");
            }
            var datasource = mysql
                    ? new DriverManagerDataSource(url, "root", System.getenv("PAYMENT_TEST_MYSQL_PASSWORD"))
                    : new DriverManagerDataSource("jdbc:h2:mem:payment_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
            var jdbc = new JdbcTemplate(datasource);
            jdbc.execute("DROP TABLE IF EXISTS mq_outbox, t_payment_order, t_id_segment");
            String ddl = Files.readString(Path.of(System.getProperty("basedir"), "../docs/sql/v1.0/V100__payment_schema.sql"));
            if (!mysql) {
                ddl = ddl.replaceAll("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='[^']*'", "")
                        .replace(" CHARACTER SET ascii COLLATE ascii_bin", "");
            }
            for (String statement : ddl.split(";")) {
                if (statement.contains("CREATE TABLE")) jdbc.execute(statement);
            }
            return datasource;
        }

        @Bean DataSourceTransactionManager transactionManager(DataSource datasource) {
            return new DataSourceTransactionManager(datasource);
        }

        @Bean SqlSessionTemplate session(DataSource datasource) throws Exception {
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(datasource);
            factory.setMapperLocations(new ClassPathResource("mybatis/mapper/MqOutboxMapper.xml"),
                    new ClassPathResource("mybatis/mapper/PaymentOrderMapper.xml"));
            return new SqlSessionTemplate(factory.getObject());
        }

        @Bean MqOutboxMapper outboxMapper(SqlSessionTemplate session) { return session.getMapper(MqOutboxMapper.class); }
        @Bean PaymentOrderMapper paymentMapper(SqlSessionTemplate session) { return session.getMapper(PaymentOrderMapper.class); }
        @Bean OrderProvider orders() { return mock(OrderProvider.class); }
        @Bean PayChannelProvider channel() { return mock(PayChannelProvider.class); }
        @Bean AtomicBoolean failOutbox() { return new AtomicBoolean(); }

        @Bean SegmentIdGenerator ids() {
            var next = new AtomicLong();
            var generator = mock(SegmentIdGenerator.class);
            when(generator.nextId()).thenAnswer(call -> next.incrementAndGet());
            return generator;
        }

        @Bean IntegrationMessagePublisher publisher(OutboxRepository repository, AtomicBoolean failOutbox) {
            var writer = new OutboxWriter();
            ReflectionTestUtils.setField(writer, "repository", repository);
            ReflectionTestUtils.setField(writer, "dispatcher", mock(OutboxDispatcher.class));
            return (topic, tag, payload, key, dedup, shard) -> {
                writer.publish(topic, tag, payload, key, dedup, shard);
                if (failOutbox.getAndSet(false)) throw new IllegalStateException("simulated rollback after writing outbox");
            };
        }
    }

    @Test
    void concurrentCreationReturnsOnlyTheCommittedPaymentAndItsOriginalForm() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(Config.class);
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var gateway = context.getBean(PayChannelProvider.class);
            var bothGenerated = new CyclicBarrier(2);
            stubOrder(context, 101L);
            when(gateway.pagePay(anyString(), eq(9900L), anyString(), anyLong())).thenAnswer(call -> {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                bothGenerated.await(5, TimeUnit.SECONDS);
                return new PaymentPage("form-" + call.getArgument(0), null);
            });
            var app = context.getBean(PaymentApplicationService.class);
            var request = CreatePaymentCommandDTO.builder().orderId(101L).build();
            var first = executor.submit(() -> app.createPayment(request, 20L));
            var second = executor.submit(() -> app.createPayment(request, 20L));
            var left = first.get(8, TimeUnit.SECONDS);
            var right = second.get(8, TimeUnit.SECONDS);
            assertEquals(left.getPaymentNo(), right.getPaymentNo());
            assertEquals("form-" + left.getPaymentNo(), right.getPayForm());
            assertEquals(1, jdbc(context).queryForObject("SELECT COUNT(*) FROM t_payment_order", Integer.class));
        }
    }

    @Test
    void queryAndCallbackRaceProducesOneDurablePaymentEvent() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(Config.class);
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            String paymentNo = create(context, 101L);
            JdbcTemplate jdbc = jdbc(context);
            long now = System.currentTimeMillis();
            jdbc.update("UPDATE t_payment_order SET next_query_at = 0 WHERE order_id = 101");
            var gateway = context.getBean(PayChannelProvider.class);
            var trade = new TradeResult(TradeStatus.PAID, paymentNo, "A1", 9900L, now, "{}");
            var bothReceived = new CyclicBarrier(2);
            when(gateway.queryTrade(paymentNo)).thenAnswer(call -> {
                bothReceived.await(5, TimeUnit.SECONDS);
                return trade;
            });
            when(gateway.verifyNotify(anyMap())).thenAnswer(call -> {
                bothReceived.await(5, TimeUnit.SECONDS);
                return trade;
            });

            var query = executor.submit(() -> context.getBean(PaymentReconciliationService.class).scanDuePayments());
            var callback = executor.submit(() -> context.getBean(PaymentApplicationService.class)
                    .handleAlipayNotify(AlipayNotifyCommandDTO.builder().params(Map.of()).build()));
            query.get(8, TimeUnit.SECONDS);
            assertEquals("success", callback.get(8, TimeUnit.SECONDS));
            assertEquals(now, context.getBean(PaymentOrderRepository.class).findByOrderId(101L).getPaidAt());
            assertEquals(1, eventCount(jdbc, "PaymentSucceeded"));
        }
    }

    @Test
    void cutoffRechecksAfterCloseAndRecoversPaymentThatWonTheChannelRace() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            String paymentNo = create(context, 101L);
            long deadline = System.currentTimeMillis() - 1000;
            jdbc(context).update("UPDATE t_payment_order SET payment_deadline_at = ? WHERE order_id = 101", deadline);
            var gateway = context.getBean(PayChannelProvider.class);
            when(gateway.queryTrade(paymentNo)).thenReturn(
                    new TradeResult(TradeStatus.WAITING, paymentNo, null, null, null, null),
                    new TradeResult(TradeStatus.PAID, paymentNo, "A1", 9900L, deadline - 1000, "{}"));

            var result = context.getBean(PaymentReconciliationService.class).queryPaymentDecision(101L, deadline);
            assertEquals(PaymentDecisionDTO.Status.PAID, result.getStatus());
            verify(gateway).closeTrade(paymentNo);
            assertEquals(1, eventCount(jdbc(context), "PaymentSucceeded"));
        }
    }

    @Test
    void refundRecoversFromLocalRollbackAfterChannelSucceeded() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            String paymentNo = create(context, 101L);
            long now = System.currentTimeMillis();
            var transactions = context.getBean(PaymentTransactions.class);
            transactions.confirmPayment(101L, new TradeResult(TradeStatus.PAID, paymentNo, "A1", 9900L, now, "{}"), false);
            var gateway = context.getBean(PayChannelProvider.class);
            var repository = context.getBean(PaymentOrderRepository.class);
            var result = new RefundResult(RefundStatus.SUCCEEDED, 9900L, now + 1000, "{}");
            when(gateway.queryRefund(paymentNo, "R1")).thenReturn(new RefundResult(RefundStatus.NOT_FOUND, null, null, "{}"));
            when(gateway.refund(paymentNo, 9900L, "R1", "reason")).thenAnswer(call -> {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                assertEquals("REFUNDING", repository.findByOrderId(101L).getStatus());
                return result;
            });
            var refunds = context.getBean(PaymentRefundApplicationService.class);
            context.getBean(AtomicBoolean.class).set(true);

            refunds.handleRefundPayment(new RefundPaymentCommandMessage("R1", "AFTER_SALES", 1L, 101L, 9900L, "reason"));
            assertEquals("REFUNDING", repository.findByOrderId(101L).getStatus());
            assertEquals(0, eventCount(jdbc(context), "PaymentRefunded"));

            when(gateway.queryRefund(paymentNo, "R1")).thenReturn(result);
            jdbc(context).update("UPDATE t_payment_order SET next_refund_retry_at = 0 WHERE order_id = 101");
            refunds.scanDueRefunds();
            refunds.handleRefundPayment(new RefundPaymentCommandMessage("R1", "AFTER_SALES", 1L, 101L, 9900L, "reason"));

            assertEquals("REFUNDED", repository.findByOrderId(101L).getStatus());
            assertEquals(1, eventCount(jdbc(context), "PaymentRefunded"));
            verify(gateway, times(1)).refund(paymentNo, 9900L, "R1", "reason");
        }
    }

    @Test
    void explicitChannelRejectionPublishesFailureAndHigherVersionRetriesSameRefundNo() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            String paymentNo = create(context, 101L);
            long now = System.currentTimeMillis();
            context.getBean(PaymentTransactions.class).confirmPayment(101L,
                    new TradeResult(TradeStatus.PAID, paymentNo, "A1", 9900L, now, "{}"), false);
            var gateway = context.getBean(PayChannelProvider.class);
            var refunds = context.getBean(PaymentRefundApplicationService.class);
            var repository = context.getBean(PaymentOrderRepository.class);
            when(gateway.queryRefund(paymentNo, "R1")).thenReturn(new RefundResult(RefundStatus.NOT_FOUND, null, null, null));
            when(gateway.refund(paymentNo, 9900L, "R1", "reason"))
                    .thenReturn(new RefundResult(RefundStatus.REJECTED, null, null, "CHANNEL_REJECTION"),
                            new RefundResult(RefundStatus.SUCCEEDED, 9900L, now + 1000, "{}"));

            var first = new RefundPaymentCommandMessage("R1", "ORDER", 2L, 101L, 9900L, "reason");
            refunds.handleRefundPayment(first);
            refunds.handleRefundPayment(first);
            assertEquals("REFUND_FAILED", repository.findByOrderId(101L).getStatus());
            assertEquals("ORDER", repository.findByOrderId(101L).getRefundSource());
            assertEquals(1, eventCount(jdbc(context), "PaymentRefundFailed"));
            assertThrows(AppException.class, () -> refunds.handleRefundPayment(
                    new RefundPaymentCommandMessage("R1", "AFTER_SALES", 4L, 101L, 9900L, "reason")));
            verify(gateway, times(1)).refund(paymentNo, 9900L, "R1", "reason");

            refunds.handleRefundPayment(new RefundPaymentCommandMessage("R1", "ORDER", 4L, 101L, 9900L, "reason"));
            assertEquals("REFUNDED", repository.findByOrderId(101L).getStatus());
            assertEquals(1, eventCount(jdbc(context), "PaymentRefunded"));
            for (String tag : new String[]{"PaymentRefundFailed", "PaymentRefunded"}) {
                String payload = jdbc(context).queryForObject("SELECT payload_json FROM mq_outbox WHERE tag = ?", String.class, tag);
                assertEquals("ORDER", com.alibaba.fastjson.JSON.parseObject(payload).getString("refundSource"));
            }
            verify(gateway, times(2)).refund(paymentNo, 9900L, "R1", "reason");
        }
    }

    private String create(AnnotationConfigApplicationContext context, Long orderId) {
        stubOrder(context, orderId);
        when(context.getBean(PayChannelProvider.class).pagePay(anyString(), eq(9900L), anyString(), anyLong()))
                .thenReturn(new PaymentPage("form", null));
        return context.getBean(PaymentApplicationService.class)
                .createPayment(CreatePaymentCommandDTO.builder().orderId(orderId).build(), 20L).getPaymentNo();
    }

    private void stubOrder(AnnotationConfigApplicationContext context, Long orderId) {
        when(context.getBean(OrderProvider.class).getOrderInfo(orderId)).thenReturn(OrderProvider.OrderInfo.builder()
                .orderId(orderId).userId(20L).status("CREATED").payableAmount(9900L)
                .paymentDeadlineAt(System.currentTimeMillis() + 180_000).build());
    }

    private JdbcTemplate jdbc(AnnotationConfigApplicationContext context) {
        return new JdbcTemplate(context.getBean(DataSource.class));
    }

    private int eventCount(JdbcTemplate jdbc, String tag) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM mq_outbox WHERE tag = ?", Integer.class, tag);
    }

    @Test
    void closeBeforeDeadlineStillRecordsPaymentThatWonTheRace() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            String paymentNo = create(context, 101L);
            var gateway = context.getBean(PayChannelProvider.class);
            when(gateway.queryTrade(paymentNo)).thenReturn(
                    new TradeResult(TradeStatus.WAITING, paymentNo, null, null, null, null),
                    new TradeResult(TradeStatus.PAID, paymentNo, "A1", 9900L, System.currentTimeMillis(), "{}"));
            var reconciliation = context.getBean(PaymentReconciliationService.class);
            reconciliation.closePayment(101L);
            reconciliation.closePayment(101L);
            verify(gateway).closeTrade(paymentNo);
            assertEquals(1, eventCount(jdbc(context), "PaymentSucceeded"));
            assertEquals(PaymentDecisionDTO.Status.PAID, reconciliation.queryPaymentDecision(101L, 0).getStatus());
        }
    }

    @Test
    void failedCloseCheckIsResumedByTheScanner() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            String paymentNo = create(context, 101L);
            var gateway = context.getBean(PayChannelProvider.class);
            when(gateway.queryTrade(paymentNo)).thenReturn(
                    new TradeResult(TradeStatus.UNKNOWN, paymentNo, null, null, null, null),
                    new TradeResult(TradeStatus.CLOSED, paymentNo, null, null, null, null));
            var reconciliation = context.getBean(PaymentReconciliationService.class);
            var payments = context.getBean(PaymentOrderRepository.class);
            reconciliation.closePayment(101L);
            assertEquals("CLOSING", payments.findByOrderId(101L).getStatus());
            jdbc(context).update("UPDATE t_payment_order SET next_query_at = 0 WHERE order_id = 101");
            reconciliation.scanDuePayments();
            assertEquals("CLOSED", payments.findByOrderId(101L).getStatus());
            assertEquals(0, eventCount(jdbc(context), "PaymentSucceeded"));
        }
    }

    @Test
    void uncertainRefundStopsAtFiveChecksAndReviewRecoversWithoutPayingTwice() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            String paymentNo = create(context, 101L);
            long now = System.currentTimeMillis();
            context.getBean(PaymentTransactions.class).confirmPayment(101L,
                    new TradeResult(TradeStatus.PAID, paymentNo, "A1", 9900L, now, "{}"), false);
            var gateway = context.getBean(PayChannelProvider.class);
            var refunds = context.getBean(PaymentRefundApplicationService.class);
            when(gateway.queryRefund(paymentNo, "R1"))
                    .thenReturn(new RefundResult(RefundStatus.NOT_FOUND, null, null, null))
                    .thenThrow(new IllegalStateException("timeout"));
            when(gateway.refund(paymentNo, 9900L, "R1", "reason"))
                    .thenReturn(new RefundResult(RefundStatus.UNKNOWN, null, null, null));
            var command = new RefundPaymentCommandMessage("R1", "ORDER", 1L, 101L, 9900L, "reason");
            refunds.handleRefundPayment(command);
            for (int i = 1; i < 5; i++) {
                jdbc(context).update("UPDATE t_payment_order SET next_refund_retry_at = 0 WHERE order_id = 101");
                refunds.scanDueRefunds();
            }
            refunds.handleRefundPayment(command);
            refunds.scanDueRefunds();
            verify(gateway, times(5)).queryRefund(paymentNo, "R1");
            var review = refunds.listRefundReviews(null).getFirst();
            assertEquals(5, review.getAttempt());
            assertEquals("RESULT_UNKNOWN", review.getReviewReason());
            assertEquals("R1", review.getRefundNo());
            assertEquals(0, eventCount(jdbc(context), "PaymentRefundFailed"));
            assertThrows(AppException.class, () -> refunds.retryReviewedRefund(
                    new RetryReviewedRefundDTO(101L, "R1", 1L, 4)));

            doReturn(new RefundResult(RefundStatus.SUCCEEDED, 9900L, now + 1000, "{}"))
                    .when(gateway).queryRefund(paymentNo, "R1");
            var retry = new RetryReviewedRefundDTO(101L, "R1", 1L, 5);
            refunds.retryReviewedRefund(retry);
            assertThrows(AppException.class, () -> refunds.retryReviewedRefund(retry));
            assertTrue(refunds.listRefundReviews(null).isEmpty());
            assertEquals(1, eventCount(jdbc(context), "PaymentRefunded"));
            verify(gateway).refund(paymentNo, 9900L, "R1", "reason");
        }
    }

    @Test
    void mismatchedRefundAmountAllowsOnlyQueriesUntilConfirmed() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            String paymentNo = create(context, 101L);
            long now = System.currentTimeMillis();
            context.getBean(PaymentTransactions.class).confirmPayment(101L,
                    new TradeResult(TradeStatus.PAID, paymentNo, "A1", 9900L, now, "{}"), false);
            var gateway = context.getBean(PayChannelProvider.class);
            var refunds = context.getBean(PaymentRefundApplicationService.class);
            when(gateway.queryRefund(paymentNo, "R1")).thenReturn(
                    new RefundResult(RefundStatus.SUCCEEDED, 500L, now, "{}"),
                    new RefundResult(RefundStatus.NOT_FOUND, null, null, null),
                    new RefundResult(RefundStatus.SUCCEEDED, 9900L, now, "{}"));
            refunds.handleRefundPayment(new RefundPaymentCommandMessage("R1", "ORDER", 1L, 101L, 9900L, "reason"));
            assertEquals("AMOUNT_MISMATCH", refunds.listRefundReviews(null).getFirst().getReviewReason());
            refunds.retryReviewedRefund(new RetryReviewedRefundDTO(101L, "R1", 1L, 1));
            assertEquals("AMOUNT_MISMATCH", refunds.listRefundReviews(null).getFirst().getReviewReason());
            assertEquals(0, eventCount(jdbc(context), "PaymentRefunded"));
            refunds.retryReviewedRefund(new RetryReviewedRefundDTO(101L, "R1", 1L, 2));
            assertEquals(1, eventCount(jdbc(context), "PaymentRefunded"));
            verify(gateway, never()).refund(anyString(), anyLong(), anyString(), anyString());
        }
    }
}
