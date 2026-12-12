package com.github.chenzm77.marketing.trigger.coupon;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponRequestDTO;
import com.github.chenzm77.marketing.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.marketing.app.service.OrderCouponApplicationService;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.trigger.MarketingIntegrationTestConfig;
import com.github.chenzm77.marketing.trigger.mq.OrderCreationAbortedEventConsumer;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "MARKETING_TEST_MYSQL_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "MARKETING_TEST_REDIS_URL", matches = ".+")
class OrderCouponIntegrationTest {
    @Test
    void twoOrdersRacingForTheSameCouponLeaveOnlyTheWinningReservation() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(MarketingIntegrationTestConfig.class);
             var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var coupons = context.getBean(UserCouponRepository.class);
            var marketing = context.getBean(OrderCouponApplicationService.class);
            var template = CouponTemplate.builder().templateId(321L).spuId(87L).discountAmount(50L)
                    .effectiveType("AFTER_RECEIVE").validDurationSeconds(3600L).build();
            var coupon = template.issueTo(2, System.currentTimeMillis());
            coupons.save(coupon);
            long firstId = coupon.getUserCouponId() + 2_000_000L;
            var gate = new CountDownLatch(1);
            var results = List.of(firstId, firstId + 1).stream().map(orderId -> threads.submit(() -> {
                gate.await();
                try {
                    marketing.tryReserveOrderCoupon(couponTry(orderId, coupon.getUserCouponId()));
                    return true;
                } catch (AppException failure) {
                    assertEquals(ResponseCode.COUPON_STATUS_INVALID.getCode(), failure.getCode());
                    return false;
                }
            })).toList();
            gate.countDown();
            boolean firstWon = results.getFirst().get(10, TimeUnit.SECONDS);
            assertNotEquals(firstWon, results.getLast().get(10, TimeUnit.SECONDS));
            long winner = firstWon ? firstId : firstId + 1;
            assertEquals(winner, coupons.findById(coupon.getUserCouponId()).getReservationOrderId());
            assertEquals("RESERVED", marketing.queryOrderCouponReservation(winner).getStatus());
            assertNull(marketing.queryOrderCouponReservation(firstWon ? firstId + 1 : firstId));
        }
    }

    @Test
    void reconciliationPagesAllReservationsWithTheSameCreationTime() {
        try (var context = new AnnotationConfigApplicationContext(MarketingIntegrationTestConfig.class)) {
            var repository = context.getBean(OrderCouponRepository.class);
            var sql = new JdbcTemplate(context.getBean(DataSource.class));
            var tx = new org.springframework.transaction.support.TransactionTemplate(
                    context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
            tx.executeWithoutResult(transaction -> {
                for (long id : List.of(-31L, -32L, -33L)) {
                    sql.update("INSERT INTO t_order_coupon (order_id, status, create_time, update_time) VALUES (?, 'RESERVED', 1, 1)", id);
                }
                var first = repository.findReservedBefore(2L, null, null, 2);
                assertEquals(List.of(-33L, -32L), first.stream().map(OrderCoupon::getOrderId).toList());
                var last = first.getLast();
                var second = repository.findReservedBefore(2L, last.getCreateTime(), last.getOrderId(), 2);
                assertEquals(List.of(-31L), second.stream().map(OrderCoupon::getOrderId).toList());
                transaction.setRollbackOnly();
            });
        }
    }

    @Test
    void abortOnlyCreatesATombstoneForAnOrderThatRequestedACoupon() {
        try (var context = new AnnotationConfigApplicationContext(MarketingIntegrationTestConfig.class, OrderCreationAbortedEventConsumer.class)) {
            var consumer = context.getBean(OrderCreationAbortedEventConsumer.class);
            var marketing = context.getBean(OrderCouponApplicationService.class);
            consumer.onMessage(OrderCreationAbortedEventMessage.builder().orderId(-9101L).build());
            assertNull(marketing.queryOrderCouponReservation(-9101L));
            consumer.onMessage(OrderCreationAbortedEventMessage.builder().orderId(-9102L).userCouponId(9L).build());
            assertEquals("CREATION_CANCELLED", marketing.queryOrderCouponReservation(-9102L).getStatus());
        }
    }

    @Test
    void concurrentTryAndCancelSerializeByOrderAndNeverReleaseAnotherOrdersCoupon() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(MarketingIntegrationTestConfig.class);
             var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var coupons = context.getBean(UserCouponRepository.class);
            var marketing = context.getBean(OrderCouponApplicationService.class);
            var template = CouponTemplate.builder().templateId(123L).spuId(87L).discountAmount(50L)
                    .effectiveType("AFTER_RECEIVE").validDurationSeconds(3600L).build();
            var coupon = template.issueTo(2, System.currentTimeMillis());
            coupons.save(coupon);
            long orderA = coupon.getUserCouponId();
            long orderB = orderA + 1_000_000L;
            var requestA = couponTry(orderA, coupon.getUserCouponId());
            var requestB = couponTry(orderB, coupon.getUserCouponId());
            var start = new CountDownLatch(1);
            var reserve = threads.submit(() -> {
                start.await();
                try {
                    assertEquals("RESERVED", marketing.tryReserveOrderCoupon(requestA).getStatus());
                } catch (AppException error) {
                    assertEquals(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(), error.getCode());
                }
                return null;
            });
            var cancel = threads.submit(() -> {
                start.await();
                marketing.cancelOrderCreation(orderA);
                return null;
            });
            start.countDown();
            reserve.get(10, TimeUnit.SECONDS);
            cancel.get(10, TimeUnit.SECONDS);
            assertEquals("CREATION_CANCELLED", marketing.queryOrderCouponReservation(orderA).getStatus());
            assertEquals("AVAILABLE", coupons.findById(coupon.getUserCouponId()).getStatus());

            var retries = new CountDownLatch(1);
            Callable<String> retry = () -> {
                retries.await();
                return marketing.tryReserveOrderCoupon(requestB).getStatus();
            };
            var first = threads.submit(retry);
            var second = threads.submit(retry);
            retries.countDown();
            assertEquals("RESERVED", first.get(10, TimeUnit.SECONDS));
            assertEquals("RESERVED", second.get(10, TimeUnit.SECONDS));
            var thirdOrder = couponTry(orderB + 1, coupon.getUserCouponId());
            assertThrows(AppException.class, () -> marketing.tryReserveOrderCoupon(thirdOrder));
            assertNull(marketing.queryOrderCouponReservation(thirdOrder.getOrderId()));
            marketing.cancelOrderCreation(orderA);
            assertThrows(AppException.class, () -> marketing.tryReserveOrderCoupon(requestA));
            assertEquals(orderB, coupons.findById(coupon.getUserCouponId()).getReservationOrderId());

            marketing.restoreOrderCoupon("refund-before-use", orderB);
            marketing.tryReserveOrderCoupon(thirdOrder);
            marketing.useOrderCoupon(orderB);
            marketing.confirmOrderCreation(orderB);
            assertEquals("RESTORED", marketing.queryOrderCouponReservation(orderB).getStatus());
            assertEquals(thirdOrder.getOrderId(), coupons.findById(coupon.getUserCouponId()).getReservationOrderId());
        }
    }

    private TryReserveOrderCouponRequestDTO couponTry(long orderId, long couponId) {
        return TryReserveOrderCouponRequestDTO.builder().orderId(orderId).userId(2L).userCouponId(couponId)
                .spuId(87L).expectedDiscountAmount(50L).baseAmount(100L).build();
    }

    @Test
    void refundReplayLoadsTheSameRefundNoAndRestoresTheCouponOnlyOnce() {
        try (var context = new AnnotationConfigApplicationContext(MarketingIntegrationTestConfig.class)) {
            var coupons = context.getBean(UserCouponRepository.class);
            var marketing = context.getBean(OrderCouponApplicationService.class);
            var template = CouponTemplate.builder().templateId(123L).spuId(87L).discountAmount(50L)
                    .effectiveType("AFTER_RECEIVE").validDurationSeconds(60L).build();
            var coupon = template.issueTo(2, System.currentTimeMillis());
            coupons.save(coupon);
            // 使用该测试独占的用户券 ID 生成唯一订单号。
            long orderId = coupon.getUserCouponId();
            marketing.tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO.builder()
                    .orderId(orderId).userId(2L).userCouponId(coupon.getUserCouponId())
                    .spuId(87L).expectedDiscountAmount(50L).baseAmount(100L).build());
            marketing.useOrderCoupon(orderId);
            marketing.restoreOrderCoupon("refund-1", orderId);
            marketing.restoreOrderCoupon("refund-1", orderId);
            assertEquals("RESTORED", marketing.queryOrderCouponReservation(orderId).getStatus());
            assertEquals("AVAILABLE", coupons.findById(coupon.getUserCouponId()).getStatus());
            assertThrows(AppException.class, () -> marketing.restoreOrderCoupon("other-refund", orderId));
        }
    }
}
