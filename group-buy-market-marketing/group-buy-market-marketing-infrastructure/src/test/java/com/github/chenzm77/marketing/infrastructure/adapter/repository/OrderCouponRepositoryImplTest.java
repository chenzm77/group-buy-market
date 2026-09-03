package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.OrderCouponPO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class OrderCouponRepositoryImplTest {

    @Test
    void savePropagatesGeneratedIdToAggregate() {
        MarketingMapper mapper = mock(MarketingMapper.class);
        OrderCouponRepositoryImpl repository = new OrderCouponRepositoryImpl();
        ReflectionTestUtils.setField(repository, "mapper", mapper);
        doAnswer(invocation -> {
            invocation.<OrderCouponPO>getArgument(0).setId(81L);
            return null;
        }).when(mapper).insertOrderCoupon(any(OrderCouponPO.class));

        OrderCoupon coupon = new OrderCoupon();
        coupon.reserveAsNew(1001L, 2001L, 3001L, 4001L, 500L, "fingerprint");
        repository.save(coupon);

        assertEquals(81L, coupon.getId());
    }
}
