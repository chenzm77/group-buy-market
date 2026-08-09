package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.infrastructure.dao.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.UserCouponPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class UserCouponRepositoryImpl implements UserCouponRepository {

    @Resource
    private MarketingMapper mapper;

    @Override
    public UserCoupon findById(Long userCouponId) {
        return toEntity(mapper.selectUserCouponById(userCouponId));
    }

    @Override
    public UserCoupon findByReservationRequestId(String requestId) {
        return toEntity(mapper.selectUserCouponByReservationRequestId(requestId));
    }

    @Override
    public List<UserCoupon> findAvailableByUserAndSpu(Long userId, Long spuId) {
        return mapper.selectUserCouponAvailable(userId, spuId).stream()
                .map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public int countByUserAndTemplate(Long userId, Long templateId) {
        return mapper.countUserCouponByUserTemplate(userId, templateId);
    }

    @Override
    public void save(UserCoupon coupon) {
        if (coupon.getUserCouponId() == null) {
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
                .reservationExpireTime(p.getReservationExpireTime()).lockOrderId(p.getLockOrderId())
                .usedOrderId(p.getUsedOrderId()).restoreRefundId(p.getRestoreRefundId())
                .version(p.getVersion()).createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    private UserCouponPO toPO(UserCoupon c) {
        return UserCouponPO.builder()
                .userCouponId(c.getUserCouponId()).templateId(c.getTemplateId()).userId(c.getUserId())
                .spuId(c.getSpuId()).discountAmountSnapshot(c.getDiscountAmountSnapshot())
                .status(c.getStatus()).receivedAt(c.getReceivedAt()).validFrom(c.getValidFrom())
                .validUntil(c.getValidUntil()).reservationRequestId(c.getReservationRequestId())
                .reservationExpireTime(c.getReservationExpireTime()).lockOrderId(c.getLockOrderId())
                .usedOrderId(c.getUsedOrderId()).restoreRefundId(c.getRestoreRefundId())
                .version(c.getVersion()).createTime(c.getCreateTime()).updateTime(c.getUpdateTime())
                .build();
    }
}
