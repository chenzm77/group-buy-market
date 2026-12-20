package com.github.chenzm77.groupbuy.trigger.lifecycle;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupRequestDTO;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.groupbuy.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.groupbuy.app.acl.OrderPaymentReviewProvider;
import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.app.port.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.groupbuy.app.port.TeamRankingRepository;
import com.github.chenzm77.groupbuy.app.service.*;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.infrastructure.adapter.ranking.TeamRankingRepositoryImpl;
import com.github.chenzm77.groupbuy.infrastructure.adapter.repository.*;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMapper;
import com.github.chenzm77.groupbuy.infrastructure.util.segment.SegmentAllocator;
import com.github.chenzm77.groupbuy.infrastructure.util.segment.SegmentIdGenerator;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.context.annotation.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "GROUPBUY_TEST_MYSQL_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "GROUPBUY_TEST_REDIS_URL", matches = ".+")
class GroupBuyLifecycleIntegrationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = TeamMapper.class)
    @Import({GroupReservationApplicationService.class, TeamApplicationService.class, GroupBuyQueryApplicationService.class,
            GroupReservationReconciliationService.class, TeamRankingProjection.class, TeamRankingRepositoryImpl.class,
            TeamRepositoryImpl.class, GroupOrderReservationRepositoryImpl.class, ActivityStatsRepositoryImpl.class,
            SegmentAllocator.class, SegmentIdGenerator.class})
    static class TestConfig {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(System.getenv("GROUPBUY_TEST_MYSQL_URL"), "root",
                    System.getenv("GROUPBUY_TEST_MYSQL_PASSWORD"));
        }

        @Bean DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean SqlSessionFactory sqlSessionFactory(DataSource source) throws Exception {
            var factory = new SqlSessionFactoryBean();
            factory.setDataSource(source);
            var configuration = new org.apache.ibatis.session.Configuration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver().getResources("classpath*:mybatis/mapper/*Mapper.xml"));
            return factory.getObject();
        }

        @Bean(destroyMethod = "shutdown") RedissonClient redis() {
            var config = new Config();
            config.useSingleServer().setAddress(System.getenv("GROUPBUY_TEST_REDIS_URL"));
            return Redisson.create(config);
        }

        @Bean IntegrationMessagePublisher publisher() { return mock(IntegrationMessagePublisher.class); }
        @Bean OrderPaymentReviewProvider paymentReview() {
            var provider = mock(OrderPaymentReviewProvider.class);
            when(provider.review(anyLong(), anyLong())).thenReturn(
                    new OrderPaymentReviewProvider.Review(OrderPaymentReviewProvider.Status.SETTLED, null));
            return provider;
        }
        @Bean OrderCreationDecisionProvider orders() { return mock(OrderCreationDecisionProvider.class); }
    }

    @Test
    void lastSeatIsExclusiveAndOnlyPaidOrdersAreSentToFulfill() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class);
             var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var reservations = context.getBean(GroupReservationApplicationService.class);
            var teams = context.getBean(TeamRepository.class);
            var lifecycle = context.getBean(TeamApplicationService.class);
            var ranking = context.getBean(TeamRankingProjection.class);
            var query = context.getBean(GroupBuyQueryApplicationService.class);
            var opened = reservations.tryReserveGroupSeat(open(101, 11, 3));
            Long teamId = opened.getTeamId();
            reservations.confirmOrderCreation(101L);
            reservations.confirmOrderCreation(101L);
            reservations.tryReserveGroupSeat(join(102, 11, teamId));
            // 支付早于单独的 Confirm，完成隐式确认。
            lifecycle.memberPaid(101L, System.currentTimeMillis());
            lifecycle.memberPaid(102L, System.currentTimeMillis());
            assertEquals("FORMING", teams.findById(teamId).getStatus());
            ranking.refresh(teamId);
            assertEquals(1, query.serveForShopDetail(new ShopDetailGroupRequestDTO(11L)).getTopWaitingTeams().size());

            var gate = new CountDownLatch(1);
            var attempts = List.of(103L, 104L).stream().map(orderId -> threads.submit(() -> {
                gate.await();
                try {
                    reservations.tryReserveGroupSeat(join(orderId, 11, teamId));
                    return orderId;
                } catch (AppException denied) {
                    assertEquals("1002", denied.getCode());
                    return 0L;
                }
            })).toList();
            gate.countDown();
            long winner = attempts.getFirst().get(5, TimeUnit.SECONDS) + attempts.getLast().get(5, TimeUnit.SECONDS);
            assertTrue(winner == 103 || winner == 104);
            assertEquals(3, teams.findById(teamId).getLockedCount());
            assertNull(reservations.queryGroupOrderReservation(winner == 103 ? 104L : 103L));
            ranking.refresh(teamId);
            assertTrue(query.serveForShopDetail(new ShopDetailGroupRequestDTO(11L)).getTopWaitingTeams().isEmpty());

            reservations.cancelOrderCreation(winner);
            ranking.refresh(teamId);
            assertEquals(1, query.serveForShopDetail(new ShopDetailGroupRequestDTO(11L)).getTopWaitingTeams().size());
            reservations.tryReserveGroupSeat(join(105, 11, teamId));
            lifecycle.memberPaid(105L, System.currentTimeMillis());
            lifecycle.memberPaid(105L, System.currentTimeMillis());
            assertEquals(3, teams.findById(teamId).getPaidCount());
            var event = org.mockito.ArgumentCaptor.forClass(TeamSucceededEvent.class);
            verify(context.getBean(IntegrationMessagePublisher.class))
                    .publish(eq("groupbuy-event-topic"), eq("TeamSucceeded"), event.capture(), any(), any(), any());
            assertEquals(List.of(101L, 102L, 105L), event.getValue().getOrderIds().stream().sorted().toList());
            var stats = context.getBean(ActivityStatsRepository.class);
            assertNull(stats.queryByActivityId(11L));
            stats.flushPending(256);
            assertEquals(1, stats.queryByActivityId(11L).getSuccessTeamCount());
            assertEquals(0, stats.queryByActivityId(11L).getActiveTeamCount());
            assertEquals(3, stats.queryByActivityId(11L).getSuccessMemberCount());
            assertEquals(0, stats.flushPending(256));
        }
    }

    @Test
    void tryAndCancelUseOneOrderBranchAndLateTryCannotCreateAMember() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class);
             var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var reservations = context.getBean(GroupReservationApplicationService.class);
            var teams = context.getBean(TeamRepository.class);
            var gate = new CountDownLatch(1);
            var tryAttempt = threads.submit(() -> {
                gate.await();
                try {
                    reservations.tryReserveGroupSeat(open(201, 21, 2));
                } catch (AppException conflict) {
                    assertEquals("4004", conflict.getCode());
                }
                return null;
            });
            var cancel = threads.submit(() -> {
                gate.await();
                reservations.cancelOrderCreation(201L);
                return null;
            });
            gate.countDown();
            tryAttempt.get(5, TimeUnit.SECONDS);
            cancel.get(5, TimeUnit.SECONDS);
            assertEquals("CANCELLED", reservations.queryGroupOrderReservation(201L).getStatus());
            assertThrows(AppException.class, () -> reservations.tryReserveGroupSeat(open(201, 21, 2)));

            reservations.cancelOrderCreation(202L);
            assertNull(teams.findMemberByOrderId(202L));
            assertThrows(AppException.class, () -> reservations.tryReserveGroupSeat(open(202, 21, 2)));
        }
    }

    @Test
    void closeWaitsForDecisionThenIncludesOrdersWithDelayedConfirm() {
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            var reservations = context.getBean(GroupReservationApplicationService.class);
            var reconciliation = context.getBean(GroupReservationReconciliationService.class);
            var orders = context.getBean(OrderCreationDecisionProvider.class);
            Long teamId = reservations.tryReserveGroupSeat(open(301, 31, 3)).getTeamId();
            reservations.confirmOrderCreation(301L);
            var stats = context.getBean(ActivityStatsRepository.class);
            stats.flushPending(256);
            assertEquals(1, stats.queryByActivityId(31L).getActiveTeamCount());
            reservations.tryReserveGroupSeat(join(302, 31, teamId));
            new JdbcTemplate(context.getBean(DataSource.class)).update(
                    "UPDATE t_group_team SET expire_time = ? WHERE id = ?", Instant.now().getEpochSecond(), teamId);
            when(orders.query(302L)).thenReturn(new OrderCreationDecisionProvider.OrderCreationDecision(true, "TRYING"));
            reconciliation.closeExpiredTeam(teamId);
            assertEquals("FORMING", context.getBean(TeamRepository.class).findById(teamId).getStatus());

            when(orders.query(302L)).thenReturn(new OrderCreationDecisionProvider.OrderCreationDecision(true, "COMMITTED"));
            reconciliation.closeExpiredTeam(teamId);
            reservations.confirmOrderCreation(302L);
            reconciliation.closeExpiredTeam(teamId);
            var event = org.mockito.ArgumentCaptor.forClass(TeamClosedEvent.class);
            verify(context.getBean(IntegrationMessagePublisher.class))
                    .publish(eq("groupbuy-event-topic"), eq("TeamClosed"), event.capture(), any(), any(), any());
            assertEquals(List.of(301L, 302L), event.getValue().getOrderIds().stream().sorted().toList());
            stats.flushPending(256);
            assertEquals(0, stats.queryByActivityId(31L).getActiveTeamCount());
            assertEquals(2, stats.queryByActivityId(31L).getJoinedMemberCount());
        }
    }

    @Test
    void expiredTeamWaitsForUnknownPaymentAndSucceedsWhenOnTimePaymentIsRecovered() {
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            var reservations = context.getBean(GroupReservationApplicationService.class);
            var paymentReview = context.getBean(OrderPaymentReviewProvider.class);
            var teams = context.getBean(TeamRepository.class);
            var reconciliation = context.getBean(GroupReservationReconciliationService.class);
            Long teamId = reservations.tryReserveGroupSeat(open(351, 35, 2)).getTeamId();
            reservations.confirmOrderCreation(351L);
            reservations.tryReserveGroupSeat(join(352, 35, teamId));
            reservations.confirmOrderCreation(352L);
            long deadline = Instant.now().getEpochSecond();
            context.getBean(TeamApplicationService.class).memberPaid(351L, deadline * 1000 - 1000);
            new JdbcTemplate(context.getBean(DataSource.class)).update(
                    "UPDATE t_group_team SET expire_time = ? WHERE id = ?", deadline, teamId);
            when(paymentReview.review(352L, teamId)).thenReturn(
                    new OrderPaymentReviewProvider.Review(OrderPaymentReviewProvider.Status.UNKNOWN, null),
                    new OrderPaymentReviewProvider.Review(OrderPaymentReviewProvider.Status.PAID, deadline * 1000 - 1));

            reconciliation.closeExpiredTeam(teamId);
            assertEquals("FORMING", teams.findById(teamId).getStatus());
            reconciliation.closeExpiredTeam(teamId);
            assertEquals("SUCCESS", teams.findById(teamId).getStatus());
            verify(context.getBean(IntegrationMessagePublisher.class))
                    .publish(eq("groupbuy-event-topic"), eq("TeamSucceeded"), any(), any(), any(), any());
        }
    }

    @Test
    void redisRejectsOldProjectionAndColdRankingRebuildsFromMySql() {
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            var ranking = context.getBean(TeamRankingRepository.class);
            var reservations = context.getBean(GroupReservationApplicationService.class);
            var query = context.getBean(GroupBuyQueryApplicationService.class);
            Long teamId = reservations.tryReserveGroupSeat(open(401, 41, 2)).getTeamId();
            reservations.confirmOrderCreation(401L);
            assertTrue(ranking.getTopTeamIds(41L, 10).isEmpty());
            assertEquals(teamId, query.serveForShopDetail(new ShopDetailGroupRequestDTO(41L)).getTopWaitingTeams().getFirst().getTeamId());
            assertEquals(List.of(teamId), ranking.getTopTeamIds(41L, 10));
            ranking.apply(41L, teamId, 9, null);
            ranking.apply(41L, teamId, 8, 1);
            assertTrue(ranking.getTopTeamIds(41L, 10).isEmpty());
        }
    }

    private TryReserveGroupSeatRequestDTO open(long orderId, long activityId, int size) {
        return TryReserveGroupSeatRequestDTO.builder().orderId(orderId).activityId(activityId)
                .spuId(1L).userId(2L).groupAction("OPEN_TEAM").targetCount(size).expireSeconds(900L).build();
    }

    private TryReserveGroupSeatRequestDTO join(long orderId, long activityId, long teamId) {
        return TryReserveGroupSeatRequestDTO.builder().orderId(orderId).activityId(activityId)
                .spuId(1L).userId(2L).groupAction("JOIN_TEAM").targetTeamId(teamId).build();
    }
}
