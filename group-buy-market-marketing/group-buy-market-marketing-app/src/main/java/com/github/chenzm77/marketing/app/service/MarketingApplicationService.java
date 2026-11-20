package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.api.v1_0_0.dto.*;
import com.github.chenzm77.marketing.app.integration.inbound.command.ReleaseCouponCommandMessage;
import com.github.chenzm77.marketing.app.integration.inbound.command.RestoreCouponCommandMessage;
import com.github.chenzm77.marketing.app.integration.inbound.command.UseCouponCommandMessage;
import com.github.chenzm77.marketing.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.marketing.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.service.MarketingDomainService;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationCommand;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;
import com.github.chenzm77.marketing.types.common.Constants;
import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Marketing 用例入口：接收 RPC DTO 或 MQ Message，负责事务、领域调用与响应组装。
 * OrderCoupon + UserCoupon 的本地跨聚合规则由 MarketingDomainService 负责。
 */
@Service
public class MarketingApplicationService {

    @Resource
    private MarketingDomainService marketingDomainService;

    public List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) {
        List<UserCoupon> coupons = marketingDomainService.findAvailableCoupons(userId, spuId);
        if (coupons == null) return Collections.emptyList();
        return coupons.stream().filter(UserCoupon::isAvailable)
                .map(c -> AvailableCouponDTO.builder()
                        .userCouponId(c.getUserCouponId()).templateId(c.getTemplateId())
                        .spuId(c.getSpuId()).discountAmount(c.getDiscountAmountSnapshot())
                        .validUntil(c.getValidUntil()).build())
                .collect(Collectors.toList());
    }

    public List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId,
                                                                List<SpuPriceContextDTO> contexts) {
        if (contexts == null || contexts.isEmpty()) return Collections.emptyList();
        List<SpuPriceContext> domainContexts = contexts.stream()
                .map(c -> SpuPriceContext.builder().spuId(c.getSpuId())
                        .normalMinPrice(c.getNormalMinPrice()).groupMinPrice(c.getGroupMinPrice()).build())
                .collect(Collectors.toList());
        return marketingDomainService.batchQueryBestCouponPrice(userId, domainContexts).stream()
                .map(this::toPriceResultDTO).collect(Collectors.toList());
    }

    public CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) {
        Long discount = marketingDomainService.previewCoupon(request.getUserId(),
                request.getUserCouponId(), request.getSpuId(), request.getBaseAmount());
        return CouponPreviewDTO.builder().userCouponId(request.getUserCouponId())
                .spuId(request.getSpuId()).discountAmount(discount).available(true).build();
    }

    @Transactional
    public DrawResponseDTO draw(DrawRequestDTO request) {
        DrawRecord record = marketingDomainService.draw(
                request.getRequestId(), request.getUserId(), request.getLotteryActivityId());
        return DrawResponseDTO.builder().drawId(record.getDrawId()).result(record.getResult())
                .prizeId(record.getPrizeId())
                .prizeType(Constants.DrawResult.HIT.equals(record.getResult())
                        ? Constants.LotteryPrizeType.COUPON : Constants.LotteryPrizeType.NONE)
                .userCouponId(record.getUserCouponId()).build();
    }

    @Transactional
    public TryReserveOrderCouponResponseDTO tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO request) {
        OrderCouponReservationResult result = marketingDomainService.tryReserveOrderCoupon(
                OrderCouponReservationCommand.builder().orderId(request.getOrderId())
                        .userId(request.getUserId()).userCouponId(request.getUserCouponId())
                        .spuId(request.getSpuId()).baseAmount(request.getBaseAmount())
                        .expectedDiscountAmount(request.getExpectedDiscountAmount()).build());
        return TryReserveOrderCouponResponseDTO.builder().orderId(result.getOrderId())
                .userCouponId(result.getUserCouponId()).discountAmount(result.getDiscountAmount())
                .status(result.getStatus()).build();
    }

    public CouponReservationDTO queryOrderCouponReservation(Long orderId) {
        OrderCoupon branch = marketingDomainService.queryOrderCouponReservation(orderId);
        if (branch == null) return null;
        return CouponReservationDTO.builder().requestId(null).userCouponId(branch.getUserCouponId())
                .orderId(branch.getOrderId()).spuId(branch.getSpuId())
                .discountAmount(branch.getDiscountAmountSnapshot()).status(branch.getStatus()).build();
    }

    @Transactional
    public void confirmOrderCreation(OrderCreationCommittedEventMessage message) {
        marketingDomainService.confirmOrderCreation(message.getOrderId());
    }

    @Transactional
    public void confirmOrderCreation(Long orderId) {
        marketingDomainService.confirmOrderCreation(orderId);
    }

    @Transactional
    public void cancelOrderCreation(OrderCreationAbortedEventMessage message) {
        marketingDomainService.cancelOrderCreation(message.getOrderId());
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

    private CouponPriceResultDTO toPriceResultDTO(CouponPriceResult result) {
        return CouponPriceResultDTO.builder().spuId(result.getSpuId())
                .couponAvailable(result.getCouponAvailable()).userCouponId(result.getUserCouponId())
                .discountAmount(result.getDiscountAmount()).normalCouponPrice(result.getNormalCouponPrice())
                .groupCouponPrice(result.getGroupCouponPrice()).build();
    }
}
