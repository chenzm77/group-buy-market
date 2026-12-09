package com.github.chenzm77.marketing.trigger.lottery;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.service.HomepageWheelInvalidation;
import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.service.impl.MarketingDomainServiceImpl;
import com.github.chenzm77.marketing.app.service.LotteryApplicationService;
import com.github.chenzm77.marketing.domain.lottery.service.LotteryDrawService;
import com.github.chenzm77.marketing.infrastructure.adapter.repository.*;
import com.github.chenzm77.marketing.infrastructure.cache.RedisHomepageWheelCache;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.util.segment.*;
import com.github.chenzm77.marketing.trigger.job.HomepageWheelInvalidationJob;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import static org.junit.jupiter.api.Assertions.*;
import static org.awaitility.Awaitility.await;

/** 使用已执行 Marketing 初始建表脚本的专用 MySQL 库和专用 Redis。 */
@EnabledIfEnvironmentVariable(named = "MARKETING_TEST_MYSQL_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "MARKETING_TEST_REDIS_URL", matches = ".+")
class HomepageWheelIntegrationTest {
    @TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = MarketingMapper.class)
    @Import({LotteryActivityRepositoryImpl.class, LotteryPrizeRepositoryImpl.class, DrawRecordRepositoryImpl.class,
            CouponTemplateRepositoryImpl.class, UserCouponRepositoryImpl.class, OrderCouponRepositoryImpl.class,
            MarketingApplicationService.class, MarketingDomainServiceImpl.class, SegmentIdGenerator.class,
            SegmentAllocator.class, LotteryDrawService.class, LotteryApplicationService.class, RedisHomepageWheelCache.class,
            HomepageWheelInvalidation.class, HomepageWheelInvalidationJob.class})
    static class TestConfig {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource(System.getenv("MARKETING_TEST_MYSQL_URL"),
                    System.getenv().getOrDefault("MARKETING_TEST_MYSQL_USER", "root"), System.getenv("MARKETING_TEST_MYSQL_PASSWORD"));
        }

        @Bean PlatformTransactionManager transactionManager(DataSource source) {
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

        @Bean(destroyMethod = "shutdown") RedissonClient redisClient() {
            Config config = new Config();
            config.useSingleServer().setAddress(System.getenv("MARKETING_TEST_REDIS_URL"));
            return Redisson.create(config);
        }
    }

    @Test
    void publishedWheelSurvivesRetriesAndHonoursBothDrawLimits() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            var lottery = context.getBean(LotteryApplicationService.class);
            var sql = new JdbcTemplate(context.getBean(DataSource.class));
            long now = Instant.now().getEpochSecond();
            var template = new CreateCouponTemplateDTO();
            template.setSpuId(77L);
            template.setDiscountAmount(100L);
            template.setIssueTotal(1L);
            template.setPerUserLimit(1L);
            template.setEffectiveType("AFTER_RECEIVE");
            template.setValidDurationSeconds(3600L);
            long templateId = lottery.createCouponTemplate(template);

            assertNull(lottery.getHomepageWheel());
            var request = new CreateLotteryActivityDTO();
            request.setName("首页抽券");
            request.setStartTime(now - 30);
            request.setEndTime(now + 3600);
            request.setDailyDrawLimit(1);
            request.setTotalDrawLimit(2);
            var coupon = new CreateLotteryActivityDTO.Prize();
            coupon.setLabel("商品直减一元");
            coupon.setPrizeType("COUPON");
            coupon.setTemplateId(templateId);
            coupon.setWeight(3);
            coupon.setStock(2L);
            var miss = new CreateLotteryActivityDTO.Prize();
            miss.setLabel("谢谢参与");
            miss.setPrizeType("NONE");
            miss.setWeight(1);
            request.setPrizes(List.of(coupon, miss));

            var activity = new LotteryActivityIdDTO();
            activity.setLotteryActivityId(lottery.createLotteryActivity(request));
            try {
                var wheel = lottery.getHomepageWheel();
                assertEquals(activity.getLotteryActivityId(), wheel.getLotteryActivityId());
                assertEquals(List.of("商品直减一元", "谢谢参与"), wheel.getPrizes().stream().map(HomepageWheelDTO.Prize::getLabel).toList());
                assertEquals(wheel, lottery.getHomepageWheel());
                assertThrows(AppException.class, () -> lottery.createLotteryActivity(request));
                long id = activity.getLotteryActivityId();
                assertEquals(1, lottery.getRemainingDraws(activity, 42));
                var draw = DrawRequestDTO.builder().lotteryActivityId(id).userId(42L).requestId("same-click").build();
                var gate = new CountDownLatch(1);
                try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
                    Callable<Long> click = () -> { gate.await(); return lottery.draw(draw).getDrawId(); };
                    var a = threads.submit(click);
                    var b = threads.submit(click);
                    gate.countDown();
                    assertEquals(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
                }
                assertEquals(0, lottery.getRemainingDraws(activity, 42));
                draw.setRequestId("second-click");
                assertThrows(AppException.class, () -> lottery.draw(draw));
                // 模拟跨日。每日次数重置，总次数继续累计。
                sql.update("UPDATE lottery_draw_quota SET draw_day = DATE_SUB(draw_day, INTERVAL 1 DAY) WHERE activity_id = ? AND user_id = 42", id);
                assertEquals(1, lottery.getRemainingDraws(activity, 42));
                lottery.draw(draw);
                sql.update("UPDATE lottery_draw_quota SET draw_day = DATE_SUB(draw_day, INTERVAL 1 DAY) WHERE activity_id = ? AND user_id = 42", id);
                assertEquals(0, lottery.getRemainingDraws(activity, 42));
                try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
                    var users = java.util.stream.LongStream.range(43, 51).mapToObj(userId ->
                            threads.submit(() -> lottery.draw(DrawRequestDTO.builder().requestId("second-click")
                                    .lotteryActivityId(id).userId(userId).build()))).toList();
                    for (var result : users) assertNotNull(result.get(5, TimeUnit.SECONDS).getPrizeId());
                }
                assertEquals(10, sql.queryForObject("SELECT COUNT(*) FROM draw_record WHERE activity_id = ?", Integer.class, id));
                int hits = sql.queryForObject("SELECT COUNT(*) FROM draw_record WHERE activity_id = ? AND result = 'HIT'", Integer.class, id);
                assertTrue(hits <= 1);
                assertEquals(hits, sql.queryForObject("SELECT COUNT(*) FROM user_coupon WHERE template_id = ?", Integer.class, templateId));
                assertEquals(hits, sql.queryForObject("SELECT issued_count FROM coupon_template WHERE template_id = ?", Integer.class, templateId));
                assertEquals(2 - hits, sql.queryForObject("SELECT available_stock FROM lottery_prize WHERE prize_id = ?", Integer.class, wheel.getPrizes().getFirst().getPrizeId()));
            } finally {
                lottery.stopLotteryActivity(activity);
            }
            assertNull(lottery.getHomepageWheel());

            long starts = Instant.now().getEpochSecond() + 2;
            request.setStartTime(starts);
            request.setEndTime(starts + 2);
            activity.setLotteryActivityId(lottery.createLotteryActivity(request));
            try {
                assertNull(lottery.getHomepageWheel());
                await().atMost(Duration.ofSeconds(6)).until(() -> lottery.getHomepageWheel() != null);
                await().atMost(Duration.ofSeconds(6)).until(() -> lottery.getHomepageWheel() == null);
            } finally {
                lottery.stopLotteryActivity(activity);
            }
            assertNull(context.getBean(MarketingMapper.class).selectPendingHomepageRevision());
        }
    }

    @Test
    void refundReplayLoadsTheSameRefundIdAndRestoresTheCouponOnlyOnce() {
        try (var context = new AnnotationConfigApplicationContext(TestConfig.class)) {
            var coupons = context.getBean(UserCouponRepository.class);
            var marketing = context.getBean(MarketingApplicationService.class);
            var template = CouponTemplate.builder().templateId(123L).spuId(87L).discountAmount(50L)
                    .effectiveType("AFTER_RECEIVE").validDurationSeconds(60L).build();
            var coupon = template.issueTo(2, System.currentTimeMillis());
            coupons.save(coupon);
            // 使用该测试独占的用户券 ID 生成唯一订单号。
            long orderId = coupon.getUserCouponId();
            marketing.tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO.builder()
                    .orderId(orderId).userId(2L).userCouponId(coupon.getUserCouponId())
                    .spuId(87L).expectedDiscountAmount(50L).baseAmount(100L).build());
            marketing.useOrderCoupon(orderId, Instant.now().getEpochSecond());
            marketing.restoreOrderCoupon("refund-1", orderId, "退款");
            marketing.restoreOrderCoupon("refund-1", orderId, "重投");
            assertEquals("RESTORED", marketing.queryOrderCouponReservation(orderId).getStatus());
            assertEquals("AVAILABLE", coupons.findById(coupon.getUserCouponId()).getStatus());
            assertThrows(AppException.class, () -> marketing.restoreOrderCoupon("other-refund", orderId, "冲突"));
        }
    }
}
