package com.github.chenzm77.marketing.domain.service;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;

import java.util.List;

/** v2.1：营销领域服务（跨 coupon/lottery 编排） */
public interface MarketingDomainService {

    /**
     * 下单计价前券预览：校验归属/SPU/有效期/状态/金额，返回可抵扣金额（分），不改变券状态。
     * 券被锁定/预留时返回明确不可用错误，禁止静默按原价下单。
     */
    Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount);

    /** 查询用户在某 SPU 下的可用券 */
    java.util.List<UserCoupon> findAvailableCoupons(Long userId, Long spuId);

    /** 一页批量最优券价 */
    List<CouponPriceResult> batchQueryBestCouponPrice(Long userId, List<SpuPriceContext> contexts);

    /** 抽奖（requestId 幂等；COUPON 奖品发券与 DrawRecord 同事务） */
    DrawRecord draw(String requestId, Long userId, Long lotteryActivityId);

}
