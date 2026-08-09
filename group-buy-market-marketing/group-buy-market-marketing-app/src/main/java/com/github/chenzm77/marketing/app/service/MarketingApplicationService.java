package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.message.ReleaseCouponCommand;
import com.github.chenzm77.marketing.app.message.RestoreCouponCommand;
import com.github.chenzm77.marketing.app.message.UseCouponCommand;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.service.MarketingDomainService;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class MarketingApplicationService {

    @Resource
    private MarketingDomainService marketingDomainService;

    public List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) {
        List<UserCoupon> coupons = marketingDomainService.findAvailableCoupons(userId, spuId);
        if (coupons == null) {
            return Collections.emptyList();
        }
        return coupons.stream()
                .filter(UserCoupon::isAvailable)
                .map(c -> AvailableCouponDTO.builder()
                        .userCouponId(c.getUserCouponId()).templateId(c.getTemplateId())
                        .spuId(c.getSpuId()).discountAmount(c.getDiscountAmountSnapshot())
                        .validUntil(c.getValidUntil()).build())
                .collect(Collectors.toList());
    }

    public List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts) {
        if (contexts == null || contexts.isEmpty()) {
            return Collections.emptyList();
        }
        List<SpuPriceContext> ctx = contexts.stream()
                .map(c -> SpuPriceContext.builder()
                        .spuId(c.getSpuId()).normalMinPrice(c.getNormalMinPrice())
                        .groupMinPrice(c.getGroupMinPrice()).build())
                .collect(Collectors.toList());
        return marketingDomainService.batchQueryBestCouponPrice(userId, ctx).stream()
                .map(this::toPriceResultDTO)
                .collect(Collectors.toList());
    }

    public CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) {
        Long discount = marketingDomainService.previewCoupon(
                request.getUserId(), request.getUserCouponId(), request.getSpuId(), request.getBaseAmount());
        return CouponPreviewDTO.builder()
                .userCouponId(request.getUserCouponId()).spuId(request.getSpuId())
                .discountAmount(discount).available(true)
                .build();
    }

    @Transactional
    public ReserveCouponResponseDTO reserveCoupon(ReserveCouponRequestDTO request) {
        UserCoupon c = marketingDomainService.reserveCoupon(
                request.getRequestId(), request.getUserId(), request.getUserCouponId(),
                request.getSpuId(), request.getBaseAmount());
        return ReserveCouponResponseDTO.builder()
                .requestId(request.getRequestId()).userCouponId(c.getUserCouponId())
                .discountAmount(c.getDiscountAmountSnapshot()).status(c.getStatus()).build();
    }

    @Transactional
    public void bindCouponOrder(BindCouponOrderRequestDTO request) {
        marketingDomainService.bindCouponOrder(request.getRequestId(), request.getOrderId());
    }

    @Transactional
    public void releaseCouponReservation(ReleaseCouponRequestDTO request) {
        marketingDomainService.releaseCouponReservation(request.getRequestId(), request.getReason());
    }

    public CouponReservationDTO queryCouponReservation(String requestId) {
        UserCoupon c = marketingDomainService.queryCouponReservation(requestId);
        if (c == null) {
            return null;
        }
        return CouponReservationDTO.builder()
                .requestId(requestId).userCouponId(c.getUserCouponId()).orderId(c.getLockOrderId())
                .spuId(c.getSpuId()).discountAmount(c.getDiscountAmountSnapshot()).status(c.getStatus())
                .build();
    }

    @Transactional
    public DrawResponseDTO draw(DrawRequestDTO request) {
        DrawRecord r = marketingDomainService.draw(request.getRequestId(), request.getUserId(), request.getLotteryActivityId());
        return DrawResponseDTO.builder()
                .drawId(r.getDrawId()).result(r.getResult()).prizeId(r.getPrizeId())
                .prizeType(r.getResult()).userCouponId(r.getUserCouponId()).build();
    }

    @Transactional
    public void handleUseCoupon(UseCouponCommand command) {
        marketingDomainService.useCoupon(command.getOrderId(), command.getUserCouponId());
    }

    @Transactional
    public void handleReleaseCoupon(ReleaseCouponCommand command) {
        marketingDomainService.releaseCoupon(command.getOrderId(), command.getUserCouponId(), command.getReason());
    }

    @Transactional
    public void handleRestoreCoupon(RestoreCouponCommand command) {
        marketingDomainService.restoreCoupon(command.getRefundId(), command.getOrderId(),
                command.getUserCouponId(), command.getReason());
    }

    private CouponPriceResultDTO toPriceResultDTO(CouponPriceResult r) {
        return CouponPriceResultDTO.builder()
                .spuId(r.getSpuId()).couponAvailable(r.getCouponAvailable())
                .userCouponId(r.getUserCouponId()).discountAmount(r.getDiscountAmount())
                .normalCouponPrice(r.getNormalCouponPrice()).groupCouponPrice(r.getGroupCouponPrice())
                .build();
    }
}
