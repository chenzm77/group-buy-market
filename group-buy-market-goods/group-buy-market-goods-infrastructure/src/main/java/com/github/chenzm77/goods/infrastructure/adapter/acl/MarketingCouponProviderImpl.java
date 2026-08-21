package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.goods.domain.acl.MarketingCouponProvider;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.AvailableCouponDTO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class MarketingCouponProviderImpl implements MarketingCouponProvider {

    @DubboReference(version = "1.0.0", check = false)
    private IMarketingService marketingService;

    @Override
    public List<AvailableCouponInfo> queryAvailableCoupons(Long userId, Long spuId) {
        List<AvailableCouponDTO> coupons = marketingService.queryAvailableCoupons(userId, spuId);
        if (coupons == null) {
            return Collections.emptyList();
        }
        return coupons.stream()
                .map(c -> AvailableCouponInfo.builder()
                        .userCouponId(c.getUserCouponId())
                        .templateId(c.getTemplateId())
                        .spuId(c.getSpuId())
                        .discountAmount(c.getDiscountAmount())
                        .validUntil(c.getValidUntil())
                        .build())
                .collect(Collectors.toList());
    }
}
