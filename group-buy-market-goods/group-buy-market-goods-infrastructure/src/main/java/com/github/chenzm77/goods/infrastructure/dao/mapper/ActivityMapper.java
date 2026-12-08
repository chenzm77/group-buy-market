package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.domain.activity.model.vo.ScheduledActivityPrice;
import com.github.chenzm77.goods.infrastructure.dao.po.ActivityPO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ActivityMapper {
    ActivityPO selectCurrentBySpuId(Long spuId);
    List<ScheduledActivityPrice> selectScheduledPrices(Long spuId);
    ActivityPO selectById(Long id);
    ActivityPO selectByCreationRequestId(String requestId);
    Long selectOverlappingEnabledId(@Param("spuId") Long spuId, @Param("activityId") Long activityId,
                                    @Param("creationRequestId") String creationRequestId,
                                    @Param("startTime") Long startTime, @Param("endTime") Long endTime);
    void insert(ActivityPO po);
    int finishInitialization(@Param("activityId") Long activityId, @Param("initializing") int initializing,
                             @Param("status") int status);
    void update(ActivityPO po);
    void deleteById(Long id);
}
