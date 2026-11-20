package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.github.chenzm77.marketing.api.v1_0_0.IMarketingService;
import com.github.chenzm77.marketing.api.v1_0_0.dto.AvailableCouponDTO;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MarketingCouponProviderSentinelTest {
    private final IMarketingService marketing = mock(IMarketingService.class);
    private MarketingCouponProviderImpl provider;

    @BeforeEach
    void setUp() {
        DegradeRuleManager.loadRules(List.of());
        provider = new MarketingCouponProviderImpl();
        ReflectionTestUtils.setField(provider, "marketingService", marketing);
    }

    @AfterEach
    void clearRules() {
        DegradeRuleManager.loadRules(List.of());
        RpcContext.removeContext();
    }

    @Test
    void successfulCallStillMapsCoupons() {
        AvailableCouponDTO coupon = new AvailableCouponDTO();
        coupon.setUserCouponId(9L);
        coupon.setSpuId(100L);
        coupon.setDiscountAmount(200L);
        when(marketing.queryAvailableCoupons(7L, 100L)).thenReturn(List.of(coupon));

        var result = provider.queryAvailableCouponsAsync(7L, 100L).join();
        assertEquals(1, result.size());
        assertEquals(9L, result.getFirst().getUserCouponId());
        assertEquals(200L, result.getFirst().getDiscountAmount());
    }

    @Test
    void emptyCouponResultIsNotAFailure() {
        replyWith(CompletableFuture.completedFuture(null));
        assertTrue(provider.queryAvailableCouponsAsync(7L, 100L).join().isEmpty());
    }

    @Test
    void halfOpenProbeRestoresCallsAfterDependencyRecovers() throws InterruptedException {
        DegradeRule rule = new DegradeRule(MarketingCouponProviderImpl.QUERY_COUPONS_RESOURCE);
        rule.setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_COUNT);
        rule.setCount(0);
        rule.setMinRequestAmount(1);
        rule.setStatIntervalMs(10000);
        rule.setTimeWindow(1);
        DegradeRuleManager.loadRules(List.of(rule));
        replyWith(CompletableFuture.failedFuture(new RuntimeException("unavailable")));
        assertThrows(CompletionException.class, () -> provider.queryAvailableCouponsAsync(7L, 100L).join());
        assertInstanceOf(IllegalStateException.class, assertThrows(CompletionException.class,
                () -> provider.queryAvailableCouponsAsync(7L, 100L).join()).getCause());
        verify(marketing, times(1)).queryAvailableCoupons(7L, 100L);

        doReturn(List.of()).when(marketing).queryAvailableCoupons(7L, 100L);
        Thread.sleep(1100);
        assertTrue(provider.queryAvailableCouponsAsync(7L, 100L).join().isEmpty());
        assertTrue(provider.queryAvailableCouponsAsync(7L, 100L).join().isEmpty());
        verify(marketing, times(3)).queryAvailableCoupons(7L, 100L);
    }

    @Test
    void dependencyFailuresOpenCircuitAndLaterCallsDoNotReachMarketing() {
        DegradeRule rule = new DegradeRule(MarketingCouponProviderImpl.QUERY_COUPONS_RESOURCE);
        rule.setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_RATIO);
        rule.setCount(0.5);
        rule.setMinRequestAmount(10);
        rule.setStatIntervalMs(10000);
        rule.setTimeWindow(5);
        DegradeRuleManager.loadRules(List.of(rule));
        RuntimeException original = new RuntimeException("Marketing unavailable");
        replyWith(CompletableFuture.failedFuture(original));

        for (int i = 0; i < 10; i++) {
            assertSame(original, assertThrows(CompletionException.class,
                    () -> provider.queryAvailableCouponsAsync(7L, 100L).join()).getCause());
        }
        Throwable blocked = assertThrows(CompletionException.class,
                () -> provider.queryAvailableCouponsAsync(7L, 100L).join()).getCause();
        assertInstanceOf(IllegalStateException.class, blocked);
        assertTrue(blocked.getMessage().contains("熔断"));
        verify(marketing, times(10)).queryAvailableCoupons(7L, 100L);

        // 显式清空规则后，恢复执行实际调用。
        DegradeRuleManager.loadRules(List.of());
        doReturn(List.of()).when(marketing).queryAvailableCoupons(7L, 100L);
        assertTrue(provider.queryAvailableCouponsAsync(7L, 100L).join().isEmpty());
        verify(marketing, times(11)).queryAvailableCoupons(7L, 100L);
    }

    @Test
    void circuitRecordsFailureOnlyAfterPendingRpcCompletesOnAnotherThread() throws Exception {
        DegradeRule rule = new DegradeRule(MarketingCouponProviderImpl.QUERY_COUPONS_RESOURCE);
        rule.setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_COUNT);
        rule.setCount(0);
        rule.setMinRequestAmount(1);
        rule.setStatIntervalMs(10000);
        rule.setTimeWindow(5);
        DegradeRuleManager.loadRules(List.of(rule));
        CompletableFuture<List<AvailableCouponDTO>> rpcResult = new CompletableFuture<>();
        replyWith(rpcResult);

        var first = provider.queryAvailableCouponsAsync(7L, 100L);
        var second = provider.queryAvailableCouponsAsync(7L, 100L);
        assertFalse(first.isDone());
        assertFalse(second.isDone());
        verify(marketing, times(2)).queryAvailableCoupons(7L, 100L);

        RuntimeException failure = new RuntimeException("async failure");
        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> rpcResult.completeExceptionally(failure)).get(3, TimeUnit.SECONDS);
        }
        assertSame(failure, assertThrows(CompletionException.class, first::join).getCause());
        assertSame(failure, assertThrows(CompletionException.class, second::join).getCause());
        assertInstanceOf(IllegalStateException.class, assertThrows(CompletionException.class,
                () -> provider.queryAvailableCouponsAsync(7L, 100L).join()).getCause());
        verify(marketing, times(2)).queryAvailableCoupons(7L, 100L);
    }

    private void replyWith(CompletableFuture<List<AvailableCouponDTO>> response) {
        // 模拟真实 Dubbo 代理：方法立即返回 null，真实响应由 RpcContext 中的 Future 提供。
        when(marketing.queryAvailableCoupons(7L, 100L)).thenAnswer(invocation -> {
            RpcContext.getServiceContext().setFuture(response);
            return null;
        });
    }
}
