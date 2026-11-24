package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.alibaba.csp.sentinel.AsyncEntry;
import com.alibaba.csp.sentinel.EntryType;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.Tracer;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.github.chenzm77.goods.domain.acl.MarketingCouponProvider;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.AvailableCouponDTO;
import io.opentelemetry.context.Context;
import org.apache.dubbo.rpc.RpcContext;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class MarketingCouponProviderImpl implements MarketingCouponProvider {

    public static final String QUERY_COUPONS_RESOURCE = "goods.queryUserCoupons";

    private final Supplier<IMarketingService> selectedMarketingService;

    public MarketingCouponProviderImpl(Supplier<IMarketingService> selectedMarketingService) {
        this.selectedMarketingService = selectedMarketingService;
    }

    @Override
    public CompletableFuture<List<AvailableCouponInfo>> queryAvailableCouponsAsync(Long userId, Long spuId) {
        Context requestContext = Context.current();
        AsyncEntry entry;
        try {
            // 异步 Entry 不占住发起线程的 Sentinel 上下文，可在完成回调里退出。
            entry = SphU.asyncEntry(QUERY_COUPONS_RESOURCE, EntryType.OUT);
        } catch (BlockException e) {
            // 由原有详情查询逻辑标记 couponInfoAvailable=false，不把不可用伪装成没有券。
            return CompletableFuture.failedFuture(new IllegalStateException("券信息查询暂不可用：熔断保护已触发", e));
        }

        CompletableFuture<List<AvailableCouponDTO>> response;
        try {
            IMarketingService marketingService = selectedMarketingService.get();
            response = RpcContext.getServiceContext()
                    .asyncCall(() -> marketingService.queryAvailableCoupons(userId, spuId));
        } catch (RuntimeException e) {
            try {
                Tracer.traceEntry(e, entry);
            } finally {
                entry.exit();
            }
            return CompletableFuture.failedFuture(e);
        }

        // 统计的是 RPC 的真实完成时间。先记录异常，再 exit；DTO 转换不计作下游故障。
        return response.whenComplete(requestContext.wrapConsumer((coupons, error) -> {
            try {
                if (error != null) Tracer.traceEntry(error, entry);
            } finally {
                entry.exit();
            }
        })).thenApply(requestContext.wrapFunction(this::toDomain));
    }

    private List<AvailableCouponInfo> toDomain(List<AvailableCouponDTO> coupons) {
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
