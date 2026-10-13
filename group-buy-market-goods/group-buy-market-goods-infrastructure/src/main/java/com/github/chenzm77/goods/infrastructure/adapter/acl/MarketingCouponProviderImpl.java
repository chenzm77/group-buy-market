package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.EntryType;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.Tracer;
import com.alibaba.csp.sentinel.slots.block.BlockException;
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

    public static final String QUERY_COUPONS_RESOURCE = "goods.queryUserCoupons";

    // 附加信息读调用不自动重试，避免一次请求放大为多次依赖调用。
    @DubboReference(version = "1.0.0", check = false, retries = 0, timeout = 1000)
    private IMarketingService marketingService;

    @Override
    public List<AvailableCouponInfo> queryAvailableCoupons(Long userId, Long spuId) {
        List<AvailableCouponDTO> coupons;
        Entry entry = null;
        try {
            entry = SphU.entry(QUERY_COUPONS_RESOURCE, EntryType.OUT);
            coupons = marketingService.queryAvailableCoupons(userId, spuId);
        } catch (BlockException e) {
            // 由原有详情查询逻辑标记 couponInfoAvailable=false，不把不可用伪装成没有券。
            throw new IllegalStateException("券信息查询暂不可用：熔断保护已触发", e);
        } catch (RuntimeException e) {
            // 手动 API 接入必须显式记录调用异常；在 exit 之前统计。
            Tracer.traceEntry(e, entry);
            throw e;
        } finally {
            if (entry != null) entry.exit();
        }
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
