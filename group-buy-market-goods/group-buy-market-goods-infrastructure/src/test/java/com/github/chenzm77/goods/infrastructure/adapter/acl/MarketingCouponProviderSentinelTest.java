package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.AvailableCouponDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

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
    }

    @Test
    void successfulCallStillMapsCoupons() {
        AvailableCouponDTO coupon = new AvailableCouponDTO();
        coupon.setUserCouponId(9L);
        coupon.setSpuId(100L);
        coupon.setDiscountAmount(200L);
        when(marketing.queryAvailableCoupons(7L, 100L)).thenReturn(List.of(coupon));

        var result = provider.queryAvailableCoupons(7L, 100L);
        assertEquals(1, result.size());
        assertEquals(9L, result.getFirst().getUserCouponId());
        assertEquals(200L, result.getFirst().getDiscountAmount());
    }

    @Test
    void emptyCouponResultIsNotAFailure() {
        when(marketing.queryAvailableCoupons(7L, 100L)).thenReturn(null);
        assertTrue(provider.queryAvailableCoupons(7L, 100L).isEmpty());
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
        when(marketing.queryAvailableCoupons(7L, 100L)).thenThrow(new RuntimeException("unavailable"));
        assertThrows(RuntimeException.class, () -> provider.queryAvailableCoupons(7L, 100L));
        assertThrows(IllegalStateException.class, () -> provider.queryAvailableCoupons(7L, 100L));
        verify(marketing, times(1)).queryAvailableCoupons(7L, 100L);

        doReturn(List.of()).when(marketing).queryAvailableCoupons(7L, 100L);
        Thread.sleep(1100);
        assertTrue(provider.queryAvailableCoupons(7L, 100L).isEmpty());
        assertTrue(provider.queryAvailableCoupons(7L, 100L).isEmpty());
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
        when(marketing.queryAvailableCoupons(7L, 100L)).thenThrow(original);

        for (int i = 0; i < 10; i++) {
            assertSame(original, assertThrows(RuntimeException.class,
                    () -> provider.queryAvailableCoupons(7L, 100L)));
        }
        IllegalStateException blocked = assertThrows(IllegalStateException.class,
                () -> provider.queryAvailableCoupons(7L, 100L));
        assertTrue(blocked.getMessage().contains("熔断"));
        verify(marketing, times(10)).queryAvailableCoupons(7L, 100L);

        // 显式清空规则后，恢复执行实际调用。
        DegradeRuleManager.loadRules(List.of());
        doReturn(List.of()).when(marketing).queryAvailableCoupons(7L, 100L);
        assertTrue(provider.queryAvailableCoupons(7L, 100L).isEmpty());
        verify(marketing, times(11)).queryAvailableCoupons(7L, 100L);
    }
}
