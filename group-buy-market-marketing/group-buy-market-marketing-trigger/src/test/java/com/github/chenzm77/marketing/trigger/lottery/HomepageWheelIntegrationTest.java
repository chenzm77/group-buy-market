package com.github.chenzm77.marketing.trigger.lottery;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.service.LotteryApplicationService;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import com.github.chenzm77.marketing.trigger.MarketingIntegrationTestConfig;

/** 使用已执行 Marketing 初始建表脚本的专用 MySQL 库和专用 Redis。 */
@EnabledIfEnvironmentVariable(named = "MARKETING_TEST_MYSQL_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "MARKETING_TEST_REDIS_URL", matches = ".+")
class HomepageWheelIntegrationTest {
    @Test
    void publishedWheelSurvivesRetriesAndHonoursBothDrawLimits() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(MarketingIntegrationTestConfig.class)) {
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
}
