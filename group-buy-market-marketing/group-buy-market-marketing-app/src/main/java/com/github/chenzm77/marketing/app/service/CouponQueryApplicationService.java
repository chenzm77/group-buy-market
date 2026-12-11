package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.AvailableCouponDTO;
import com.github.chenzm77.marketing.api.dto.CouponPreviewDTO;
import com.github.chenzm77.marketing.api.dto.CouponPriceResultDTO;
import com.github.chenzm77.marketing.api.dto.PreviewCouponRequestDTO;
import com.github.chenzm77.marketing.api.dto.SpuPriceContextDTO;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CouponQueryApplicationService {
    private final UserCouponRepository userCouponRepository;

    public List<AvailableCouponDTO> queryAvailableCoupons(Long userId, Long spuId) {
        List<UserCoupon> coupons = userCouponRepository.findAvailableByUserAndSpu(userId, spuId);
        if (coupons == null) return Collections.emptyList();
        return coupons.stream().filter(UserCoupon::isAvailable)
                .map(c -> AvailableCouponDTO.builder()
                        .userCouponId(c.getUserCouponId()).templateId(c.getTemplateId())
                        .spuId(c.getSpuId()).discountAmount(c.getDiscountAmountSnapshot())
                        .validUntil(c.getValidUntil()).build())
                .collect(Collectors.toList());
    }

    public CouponPreviewDTO previewCoupon(PreviewCouponRequestDTO request) {
        UserCoupon coupon = userCouponRepository.findById(request.getUserCouponId());
        if (coupon == null) {
            throw new AppException(ResponseCode.COUPON_NOT_FOUND.getCode(), ResponseCode.COUPON_NOT_FOUND.getInfo(),
                    ResponseCode.COUPON_NOT_FOUND.getCategory());
        }
        long discount = coupon.previewDiscount(request.getUserId(), request.getSpuId(), request.getBaseAmount());
        return CouponPreviewDTO.builder().userCouponId(coupon.getUserCouponId()).spuId(coupon.getSpuId())
                .discountAmount(discount).available(true).build();
    }

    public List<CouponPriceResultDTO> batchQueryBestCouponPrice(Long userId, List<SpuPriceContextDTO> contexts) {
        List<CouponPriceResultDTO> results = new ArrayList<>();
        if (userId == null || contexts == null || contexts.isEmpty()) {
            return results;
        }
        List<Long> spuIds = contexts.stream().map(SpuPriceContextDTO::getSpuId).distinct().toList();
        var couponsBySpu = userCouponRepository.findAvailableForSpus(userId, spuIds).stream()
                .collect(Collectors.groupingBy(UserCoupon::getSpuId));
        for (SpuPriceContextDTO context : contexts) {
            Long displayedPrice = context.getGroupMinPrice() != null ? context.getGroupMinPrice() : context.getNormalMinPrice();
            UserCoupon best = couponsBySpu.getOrDefault(context.getSpuId(), List.of()).stream()
                    .filter(c -> displayedPrice != null && c.getDiscountAmountSnapshot() > 0
                            && c.getDiscountAmountSnapshot() < displayedPrice)
                    .max(Comparator.comparing(UserCoupon::getDiscountAmountSnapshot))
                    .orElse(null);
            if (best == null) {
                results.add(CouponPriceResultDTO.builder()
                        .spuId(context.getSpuId()).couponAvailable(false).build());
                continue;
            }
            long discount = best.getDiscountAmountSnapshot();
            Long normalCouponPrice = context.getNormalMinPrice() == null || context.getNormalMinPrice() <= discount
                    ? null : context.getNormalMinPrice() - discount;
            Long groupCouponPrice = context.getGroupMinPrice() == null || context.getGroupMinPrice() <= discount
                    ? null : context.getGroupMinPrice() - discount;
            results.add(CouponPriceResultDTO.builder()
                    .spuId(context.getSpuId()).couponAvailable(true)
                    .userCouponId(best.getUserCouponId()).discountAmount(discount)
                    .normalCouponPrice(normalCouponPrice).groupCouponPrice(groupCouponPrice)
                    .build());
        }
        return results;
    }
}
