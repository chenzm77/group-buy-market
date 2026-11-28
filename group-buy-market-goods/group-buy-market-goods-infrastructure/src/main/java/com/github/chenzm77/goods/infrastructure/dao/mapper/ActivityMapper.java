package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.ActivityPO;
import org.apache.ibatis.annotations.Param;

public interface ActivityMapper {
    ActivityPO selectCurrentBySpuId(Long spuId);
    ActivityPO selectById(Long id);
    ActivityPO selectByCreationRequestId(String requestId);
    void insert(ActivityPO po);
    int finishInitialization(@Param("activityId") Long activityId, @Param("initializing") int initializing,
                             @Param("status") int status);
    void update(ActivityPO po);
    void deleteById(Long id);
}
