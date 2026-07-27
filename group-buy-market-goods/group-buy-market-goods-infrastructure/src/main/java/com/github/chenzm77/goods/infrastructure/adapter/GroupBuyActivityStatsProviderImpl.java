package com.github.chenzm77.goods.infrastructure.adapter;

import com.github.chenzm77.goods.domain.product.acl.GroupBuyActivityStatsProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;


@Component
public class GroupBuyActivityStatsProviderImpl implements GroupBuyActivityStatsProvider {

    private static final Logger log = LoggerFactory.getLogger(GroupBuyActivityStatsProviderImpl.class);

    @Override
    public Map<String, Object> queryActivityStats(Long activityId) {
        log.debug("Activity stats query not yet integrated, activityId={}", activityId);
        return Collections.emptyMap();
    }
}
