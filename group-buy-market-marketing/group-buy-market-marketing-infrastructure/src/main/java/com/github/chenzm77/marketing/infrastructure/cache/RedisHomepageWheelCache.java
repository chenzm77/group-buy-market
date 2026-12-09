package com.github.chenzm77.marketing.infrastructure.cache;

import com.github.chenzm77.cache.RedisCacheEntries;
import com.github.chenzm77.cache.RedisSnapshotCache;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.HomepageWheelDTO;
import com.github.chenzm77.marketing.app.port.HomepageWheelCache;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryActivity;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryPrize;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryActivityRepository;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryPrizeRepository;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import java.time.Duration;
import java.time.Instant;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Import(RedisCacheEntries.class)
public class RedisHomepageWheelCache implements HomepageWheelCache {
    private static final String KEY = "marketing:lottery:homepage";
    private final RedisSnapshotCache<HomepageWheelDTO> cache;
    private final TransactionTemplate snapshot;
    private final LotteryActivityRepository activities;
    private final LotteryPrizeRepository prizes;

    public RedisHomepageWheelCache(RedisCacheEntries entries, PlatformTransactionManager transactions,
                                  LotteryActivityRepository activities, LotteryPrizeRepository prizes) {
        this.activities = activities;
        this.prizes = prizes;
        ResponseCode busy = ResponseCode.DB_CONNECTION_BUSY;
        cache = new RedisSnapshotCache<>(entries, HomepageWheelDTO.class, 4,
                () -> new AppException(busy.getCode(), busy.getInfo(), busy.getCategory()), RedisHomepageWheelCache::ttl);
        snapshot = new TransactionTemplate(transactions);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.setReadOnly(true);
        snapshot.setTimeout(2);
    }

    @Override
    public HomepageWheelDTO current() {
        HomepageWheelDTO wheel = cache.read(KEY, () -> snapshot.execute(status -> loadWheel()));
        long now = Instant.now().getEpochSecond();
        return wheel != null && wheel.getStartTime() <= now && now <= wheel.getEndTime() ? wheel : null;
    }

    private HomepageWheelDTO loadWheel() {
        LotteryActivity activity = activities.findCurrentOrNext(Instant.now().getEpochSecond());
        if (activity == null) return null;
        HomepageWheelDTO wheel = new HomepageWheelDTO();
        wheel.setLotteryActivityId(activity.getActivityId());
        wheel.setName(activity.getName());
        wheel.setStartTime(activity.getStartTime());
        wheel.setEndTime(activity.getEndTime());
        wheel.setDailyDrawLimit(activity.getDailyDrawLimit());
        wheel.setTotalDrawLimit(activity.getTotalDrawLimit());
        wheel.setPrizes(prizes.findByActivityId(activity.getActivityId()).stream().map(this::displayPrize).toList());
        return wheel;
    }

    private HomepageWheelDTO.Prize displayPrize(LotteryPrize prize) {
        HomepageWheelDTO.Prize view = new HomepageWheelDTO.Prize();
        view.setPrizeId(prize.getPrizeId());
        view.setLabel(prize.getLabel());
        view.setPrizeType(prize.getPrizeType());
        return view;
    }

    private static Duration ttl(HomepageWheelDTO wheel) {
        if (wheel == null) return Duration.ofSeconds(30);
        // 下场可以预热。当前场的缓存最迟在结束秒之后失效，让相邻排期自然接替。
        long nowMs = System.currentTimeMillis();
        long secondsLeft = wheel.getEndTime() - nowMs / 1000;
        long ttlMs = (Math.clamp(secondsLeft, -1L, 3600L) + 1) * 1000 - nowMs % 1000;
        return Duration.ofMillis(Math.max(1, ttlMs));
    }

    @Override
    public void invalidate() {
        cache.invalidate(KEY);
    }
}
