package com.github.chenzm77.marketing.infrastructure.dao.mapper;

import java.time.LocalDate;
import com.github.chenzm77.marketing.infrastructure.dao.po.*;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface MarketingMapper {

    // ===== user_coupon =====
    UserCouponPO selectUserCouponById(Long userCouponId);
    UserCouponPO selectUserCouponByIdForUpdate(Long userCouponId);
    OrderCouponPO selectOrderCouponByOrderId(Long orderId);
    OrderCouponPO selectOrderCouponByOrderIdForUpdate(Long orderId);
    void insertOrLockOrderCoupon(OrderCouponPO po);
    int updateOrderCouponStatusCas(@Param("branch") OrderCouponPO branch, @Param("expectedStatus") String expectedStatus);
    int updateUserCouponReservation(@Param("userCouponId") Long userCouponId, @Param("expectedStatus") String expectedStatus,
                                    @Param("targetStatus") String targetStatus, @Param("orderId") Long orderId,
                                    @Param("expectedVersion") Long expectedVersion);
    int casUserCouponConfirm(@Param("userCouponId") Long userCouponId, @Param("orderId") Long orderId,
                             @Param("expectedVersion") Long expectedVersion);
    int casUserCouponRelease(@Param("userCouponId") Long userCouponId, @Param("orderId") Long orderId,
                             @Param("targetStatus") String targetStatus,
                             @Param("expectedVersion") Long expectedVersion);
    int casUserCouponUse(@Param("userCouponId") Long userCouponId, @Param("orderId") Long orderId,
                         @Param("expectedVersion") Long expectedVersion);
    int casUserCouponRestore(@Param("userCouponId") Long userCouponId, @Param("orderId") Long orderId,
                             @Param("refundId") String refundId, @Param("targetStatus") String targetStatus,
                             @Param("expectedVersion") Long expectedVersion);
    List<OrderCouponPO> selectOrderCouponReservedBefore(@Param("beforeSeconds") long beforeSeconds,
            @Param("afterCreatedAt") Long afterCreatedAt, @Param("afterOrderId") Long afterOrderId, @Param("limit") int limit);
    UserCouponPO selectUserCouponByReservationRequestId(String requestId);
    List<UserCouponPO> selectUserCouponAvailable(@Param("userId") Long userId, @Param("spuId") Long spuId, @Param("nowMs") long nowMs);
    int countUserCouponByUserTemplate(@Param("userId") Long userId, @Param("templateId") Long templateId);
    void insertUserCoupon(UserCouponPO po);
    void updateUserCoupon(UserCouponPO po);

    // ===== coupon_template =====
    CouponTemplatePO selectCouponTemplateById(Long templateId);
    List<CouponTemplatePO> selectActiveCouponTemplateBySpuId(Long spuId);
    void insertCouponTemplate(CouponTemplatePO po);
    void updateCouponTemplate(CouponTemplatePO po);
    int incrCouponTemplateIssued(@Param("templateId") Long templateId);

    // ===== lottery_activity =====
    LotteryActivityPO selectLotteryActivityById(Long activityId);
    void insertLotteryActivity(LotteryActivityPO po);
    void updateLotteryActivity(LotteryActivityPO po);

    // ===== lottery_prize =====
    List<LotteryPrizePO> selectLotteryPrizeByActivityId(Long activityId);
    LotteryPrizePO selectLotteryPrizeById(Long prizeId);
    int casDeductLotteryPrizeStock(@Param("prizeId") Long prizeId);
    void insertLotteryPrize(LotteryPrizePO po);
    void updateLotteryPrize(LotteryPrizePO po);

    // ===== draw_record =====
    DrawRecordPO selectDrawRecordByRequestId(@Param("activityId") long activityId, @Param("userId") long userId, @Param("requestId") String requestId);
    void insertDrawRecord(DrawRecordPO po);

    LotteryActivityPO selectLotteryActivityForShare(long activityId);
    LotteryActivityPO selectCurrentOrNextActivity(long now);
    boolean hasOverlappingActivity(@Param("start") long start, @Param("end") long end);
    int advanceHomepageRevision();
    Long selectPendingHomepageRevision();
    void acknowledgeHomepageInvalidation(long revision);
    void lockDrawQuota(@Param("activityId") long activityId, @Param("userId") long userId,
                       @Param("day") LocalDate day);
    int consumeDraw(@Param("activityId") long activityId, @Param("userId") long userId,
                    @Param("day") LocalDate day, @Param("dailyLimit") int dailyLimit,
                    @Param("totalLimit") int totalLimit);
    Integer remainingDraws(@Param("activityId") long activityId, @Param("userId") long userId,
                           @Param("day") LocalDate day, @Param("dailyLimit") int dailyLimit,
                           @Param("totalLimit") int totalLimit);

    CouponTemplatePO selectCouponTemplateForUpdate(long templateId);

    List<UserCouponPO> selectAvailableForSpus(@Param("userId") long userId, @Param("spuIds") List<Long> spuIds,
                                              @Param("nowMs") long nowMs);
}
