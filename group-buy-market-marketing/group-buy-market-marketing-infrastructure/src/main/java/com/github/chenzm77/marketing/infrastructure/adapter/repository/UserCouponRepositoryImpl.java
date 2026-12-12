package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.UserCouponPO;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class UserCouponRepositoryImpl implements UserCouponRepository {

    @Resource
    private MarketingMapper mapper;

    @Resource
    private SegmentIdGenerator idGenerator;

    @Override
    public UserCoupon findById(Long userCouponId) {
        return toEntity(mapper.selectUserCouponById(userCouponId));
    }

    @Override
    public UserCoupon findByIdForUpdate(Long userCouponId) {
        return toEntity(mapper.selectUserCouponByIdForUpdate(userCouponId));
    }

    @Override
    public int reserveByOrderIdCas(Long userCouponId, Long orderId, Long expectedVersion) {
        return mapper.updateUserCouponReservation(userCouponId, "AVAILABLE", "RESERVING", orderId, expectedVersion);
    }

    @Override
    public int confirmReservationCas(Long userCouponId, Long orderId, Long expectedVersion) {
        return mapper.casUserCouponConfirm(userCouponId, orderId, expectedVersion);
    }

    @Override
    public int releaseReservationCas(Long userCouponId, Long orderId, String targetStatus, Long expectedVersion) {
        return mapper.casUserCouponRelease(userCouponId, orderId, targetStatus, expectedVersion);
    }

    @Override
    public int useByOrderIdCas(Long userCouponId, Long orderId, Long expectedVersion) {
        return mapper.casUserCouponUse(userCouponId, orderId, expectedVersion);
    }

    @Override
    public int restoreByRefundCas(Long userCouponId, Long orderId, String refundNo,
                                  String targetStatus, Long expectedVersion) {
        return mapper.casUserCouponRestore(userCouponId, orderId, refundNo, targetStatus, expectedVersion);
    }

    @Override
    public UserCoupon findByReservationRequestId(String requestId) {
        return toEntity(mapper.selectUserCouponByReservationRequestId(requestId));
    }

    @Override
    public List<UserCoupon> findAvailableByUserAndSpu(Long userId, Long spuId) {
        return mapper.selectUserCouponAvailable(userId, spuId, System.currentTimeMillis()).stream()
                .map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public int countByUserAndTemplate(Long userId, Long templateId) {
        return mapper.countUserCouponByUserTemplate(userId, templateId);
    }

    @Override
    public void save(UserCoupon coupon) {
        if (coupon.getUserCouponId() == null) {
            coupon.setUserCouponId(idGenerator.nextId(SegmentBizTag.USER_COUPON));
            mapper.insertUserCoupon(toPO(coupon));
        } else {
            mapper.updateUserCoupon(toPO(coupon));
        }
    }

    private UserCoupon toEntity(UserCouponPO p) {
        if (p == null) return null;
        return UserCoupon.builder()
                .userCouponId(p.getUserCouponId()).templateId(p.getTemplateId()).userId(p.getUserId())
                .spuId(p.getSpuId()).discountAmountSnapshot(p.getDiscountAmountSnapshot())
                .status(p.getStatus()).receivedAt(p.getReceivedAt()).validFrom(p.getValidFrom())
                .validUntil(p.getValidUntil()).reservationRequestId(p.getReservationRequestId())
                .reservationExpireTime(p.getReservationExpireTime()).reservationOrderId(p.getReservationOrderId()).lockOrderId(p.getLockOrderId())
                .usedOrderId(p.getUsedOrderId()).restoreRefundNo(p.getRestoreRefundNo())
                .version(p.getVersion()).createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    private UserCouponPO toPO(UserCoupon c) {
        return UserCouponPO.builder()
                .userCouponId(c.getUserCouponId()).templateId(c.getTemplateId()).userId(c.getUserId())
                .spuId(c.getSpuId()).discountAmountSnapshot(c.getDiscountAmountSnapshot())
                .status(c.getStatus()).receivedAt(c.getReceivedAt()).validFrom(c.getValidFrom())
                .validUntil(c.getValidUntil()).reservationRequestId(c.getReservationRequestId())
                .reservationExpireTime(c.getReservationExpireTime()).reservationOrderId(c.getReservationOrderId()).lockOrderId(c.getLockOrderId())
                .usedOrderId(c.getUsedOrderId()).restoreRefundNo(c.getRestoreRefundNo())
                .version(c.getVersion()).createTime(c.getCreateTime()).updateTime(c.getUpdateTime())
                .build();
    }

    @Override
    public List<UserCoupon> findAvailableForSpus(long userId, List<Long> spuIds) {
        return mapper.selectAvailableForSpus(userId, spuIds, System.currentTimeMillis()).stream()
                .map(this::toEntity).toList();
    }
}
