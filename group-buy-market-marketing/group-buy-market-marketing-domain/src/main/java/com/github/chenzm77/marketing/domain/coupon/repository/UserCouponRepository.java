package com.github.chenzm77.marketing.domain.coupon.repository;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;

import java.util.List;

public interface UserCouponRepository {

    UserCoupon findById(Long userCouponId);

    UserCoupon findByReservationRequestId(String requestId);

    /** 用户可用券（AVAILABLE 且有效期、spuId 匹配） */
    List<UserCoupon> findAvailableByUserAndSpu(Long userId, Long spuId);

    /** 按用户 + 模板统计已领数量（perUserLimit） */
    int countByUserAndTemplate(Long userId, Long templateId);

    void save(UserCoupon coupon);
}
