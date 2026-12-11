package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;
import com.github.chenzm77.marketing.infrastructure.dao.po.OrderCouponPO;

class OrderCouponRepositoryImplTest {

    @Test
    void saveUsesOrderIdAsResourceBranchIdentity() {
        MarketingMapper mapper = mock(MarketingMapper.class);
        OrderCouponRepositoryImpl repository = new OrderCouponRepositoryImpl();
        ReflectionTestUtils.setField(repository, "mapper", mapper);
        OrderCoupon coupon = new OrderCoupon();
        coupon.reserveAsNew(1001L, 2001L, 3001L, 4001L, 500L, "fingerprint");
        repository.createOrLock(coupon);

        var proposed = ArgumentCaptor.forClass(OrderCouponPO.class);
        verify(mapper).insertOrLockOrderCoupon(proposed.capture());
        assertEquals(1001L, proposed.getValue().getOrderId());
        verify(mapper).selectOrderCouponByOrderIdForUpdate(1001L);
    }
}
