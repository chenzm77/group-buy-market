package com.github.chenzm77.search.domain.index.model.aggregate;

import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO.ActivityIndex;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 两端都包含的 Unix 秒区间，与 Goods 的活动时间判断一致。activityId 为空表示普通购买。 */
public record PricePeriod(long startTime, long endTime, Long activityId, Long price) implements Serializable {

    public boolean contains(long epochSecond) {
        return startTime <= epochSecond && epochSecond <= endTime;
    }

    public static List<PricePeriod> fromSchedule(Long normalPrice, List<ActivityIndex> activities) {
        List<PricePeriod> periods = new ArrayList<>();
        long nextStart = 0;
        List<ActivityIndex> schedule = activities.stream().sorted(Comparator.comparing(ActivityIndex::getStartTime)).toList();
        for (ActivityIndex activity : schedule) {
            long start = activity.getStartTime();
            long end = activity.getEndTime();
            // 将两场活动之间的普通价也写入索引，ES 可以直接按命中时段的价格排序。
            if (nextStart < start) {
                periods.add(new PricePeriod(nextStart, start - 1, null, normalPrice));
            }
            periods.add(new PricePeriod(start, end, activity.getActivityId(), activity.getMinPrice()));
            if (end == Long.MAX_VALUE) {
                return periods;
            }
            nextStart = end + 1;
        }
        periods.add(new PricePeriod(nextStart, Long.MAX_VALUE, null, normalPrice));
        return periods;
    }
}
