package com.github.chenzm77.goods.infrastructure.dao.mapper;

import com.github.chenzm77.goods.infrastructure.dao.po.ActivityPO;

public interface ActivityMapper {
    ActivityPO selectCurrentBySpuId(Long spuId);
    ActivityPO selectById(Long id);
    void insert(ActivityPO po);
    void update(ActivityPO po);
    void deleteById(Long id);
}
