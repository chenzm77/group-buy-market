package com.github.chenzm77.groupbuy.domain.ranking.repository;

import java.util.List;

/**
 * 活动拼团排名仓储接口（Redis ZSet）。
 * score = 还差支付人数，越小越靠前。
 * 定义在 domain 层，实现在 infrastructure 层。
 */
public interface TeamRankingRepository {

    /** 开团时加入排名 */
    void addTeam(Long activityId, Long teamId, int remainingPayments);

    /** 支付成功后 -1 */
    void decrementScore(Long activityId, Long teamId);

    /** 退款（成团前）+1 */
    void incrementScore(Long activityId, Long teamId);

    /** 成团/关团时移除 */
    void removeTeam(Long activityId, Long teamId);

    /** 获取 Top N teamId 列表（按 score 升序） */
    List<Long> getTopTeamIds(Long activityId, int limit);
}
