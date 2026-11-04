package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.app.integration.inbound.command.ReleaseCouponCommandMessage;
import com.github.chenzm77.marketing.app.integration.inbound.command.RestoreCouponCommandMessage;
import com.github.chenzm77.marketing.app.integration.inbound.command.UseCouponCommandMessage;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.service.MarketingDomainService;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationCommand;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Marketing 用例入口：负责事务边界、集成消息用例和调用领域服务；RPC 契约转换留在入口层。
 * OrderCoupon + UserCoupon 的本地跨聚合规则由 MarketingDomainService 负责。
 */
@Service
public class MarketingApplicationService {

    @Resource
    private MarketingDomainService marketingDomainService;

    public List<UserCoupon> queryAvailableCoupons(Long userId, Long spuId) {
        List<UserCoupon> coupons = marketingDomainService.findAvailableCoupons(userId, spuId);
        if (coupons == null) return Collections.emptyList();
        return coupons.stream().filter(UserCoupon::isAvailable).collect(Collectors.toList());
    }

    public List<CouponPriceResult> batchQueryBestCouponPrice(Long userId,
                                                                List<SpuPriceContext> contexts) {
        if (contexts == null || contexts.isEmpty()) return Collections.emptyList();
        return marketingDomainService.batchQueryBestCouponPrice(userId, contexts);
    }

    public Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount) {
        Long discount = marketingDomainService.previewCoupon(userId,
                userCouponId, spuId, baseAmount);
        return discount;
    }

    @Transactional
    public DrawRecord draw(String requestId, Long userId, Long lotteryActivityId) {
        DrawRecord record = marketingDomainService.draw(
                requestId, userId, lotteryActivityId);
        return record;
    }

    @Transactional
    public OrderCouponReservationResult tryReserveOrderCoupon(OrderCouponReservationCommand command) {
        return marketingDomainService.tryReserveOrderCoupon(command);
    }

    public OrderCoupon queryOrderCouponReservation(Long orderId) {
        OrderCoupon branch = marketingDomainService.queryOrderCouponReservation(orderId);
        return branch;
    }

    @Transactional
    public void confirmOrderCreation(Long orderId) {
        marketingDomainService.confirmOrderCreation(orderId);
    }

    @Transactional
    public void cancelOrderCreation(Long orderId) {
        marketingDomainService.cancelOrderCreation(orderId);
    }

    @Transactional
    public void useOrderCoupon(Long orderId, Long usedAt) {
        marketingDomainService.useOrderCoupon(orderId, usedAt);
    }

    @Transactional
    public void releaseOrderCoupon(Long orderId, String reason) {
        marketingDomainService.releaseOrderCoupon(orderId, reason);
    }

    @Transactional
    public void restoreOrderCoupon(String refundId, Long orderId, String reason) {
        marketingDomainService.restoreOrderCoupon(refundId, orderId, reason);
    }

    @Transactional
    public void handleUseCoupon(UseCouponCommandMessage command) {
        marketingDomainService.useOrderCoupon(command.getOrderId(), command.getUsedAt());
    }

    @Transactional
    public void handleReleaseCoupon(ReleaseCouponCommandMessage command) {
        marketingDomainService.releaseOrderCoupon(command.getOrderId(), command.getReason());
    }

    @Transactional
    public void handleRestoreCoupon(RestoreCouponCommandMessage command) {
        marketingDomainService.restoreOrderCoupon(
                command.getRefundId(), command.getOrderId(), command.getReason());
    }
}
