package com.github.chenzm77.marketing.domain.coupon.repository;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;

import java.util.List;

public interface UserCouponRepository {

    UserCoupon findById(Long userCouponId);

    /** TCC Try：行锁读取 */
    UserCoupon findByIdForUpdate(Long userCouponId);

    /** TCC：AVAILABLE->RESERVING CAS（校验 orderId，version+1） */
    int reserveByOrderIdCas(Long userCouponId, Long orderId, Long expectedVersion);

    /** TCC Confirm：RESERVING->LOCKED（校验 reservation_order_id=orderId，version+1） */
    int confirmReservationCas(Long userCouponId, Long orderId, Long expectedVersion);

    /** TCC Cancel / 订单释放：RESERVING/LOCKED->AVAILABLE/EXPIRED */
    int releaseReservationCas(Long userCouponId, Long orderId, String targetStatus, Long expectedVersion);

    /** Use：LOCKED/RESERVING->USED（校验 reservation_order_id=orderId，version+1） */
    int useByOrderIdCas(Long userCouponId, Long orderId, Long expectedVersion);

    /** Restore：USED/RESERVING/LOCKED->AVAILABLE/EXPIRED，校验订单归属并写入 refundId */
    int restoreByRefundCas(Long userCouponId, Long orderId, String refundId,
                           String targetStatus, Long expectedVersion);

    UserCoupon findByReservationRequestId(String requestId);

    /** 用户可用券（AVAILABLE 且有效期、spuId 匹配） */
    List<UserCoupon> findAvailableByUserAndSpu(Long userId, Long spuId);

    /** 按用户 + 模板统计已领数量（perUserLimit） */
    int countByUserAndTemplate(Long userId, Long templateId);

    void save(UserCoupon coupon);

    List<UserCoupon> findAvailableForSpus(long userId, List<Long> spuIds);
}
