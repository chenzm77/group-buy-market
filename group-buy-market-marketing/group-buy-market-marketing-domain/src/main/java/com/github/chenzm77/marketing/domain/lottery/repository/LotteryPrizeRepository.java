package com.github.chenzm77.marketing.domain.lottery.repository;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryPrize;

import java.util.List;

public interface LotteryPrizeRepository {

    List<LotteryPrize> findByActivityId(Long activityId);

    LotteryPrize findById(Long prizeId);

    /** 奖品库存 CAS：available_stock-1 WHERE available_stock>0 */
    int casDeductStock(Long prizeId);

    void save(LotteryPrize prize);
}
