package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.v1_0_0.IGroupBuyService;
import com.github.chenzm77.inventory.api.v1_0_0.IInventoryService;
import com.github.chenzm77.marketing.api.v1_0_0.IMarketingService;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** ACL 只适配 DTO，不能翻译或重新包装公共异常。 */
class ParticipantAclExceptionPropagationTest {

    @Test
    void inventoryBusinessErrorIsPropagatedUnchanged() {
        assertInventoryErrorIsUnchanged(new AppException("1002", "sold out", ErrorCategory.CONFLICT));
    }

    @Test
    void inventorySystemErrorIsAlsoPropagatedUnchanged() {
        assertInventoryErrorIsUnchanged(new AppException("500", "system error", ErrorCategory.INTERNAL));
    }

    private void assertInventoryErrorIsUnchanged(AppException original) {
        IInventoryService remote = mock(IInventoryService.class);
        when(remote.tryReserveOrderInventory(any())).thenThrow(original);
        InventoryProviderImpl provider = new InventoryProviderImpl();
        ReflectionTestUtils.setField(provider, "inventoryService", remote);

        AppException actual = assertThrows(AppException.class,
                () -> provider.tryReserveOrderInventory(11L, 21L, null,
                        Collections.singletonList(InventoryProvider.InventoryItem.builder()
                                .skuId(31L).quantity(1).build())));
        assertSame(original, actual);
    }

    @Test
    void couponConflictIsPropagatedUnchanged() {
        IMarketingService remote = mock(IMarketingService.class);
        AppException original = new AppException("4102", "conflict", ErrorCategory.CONFLICT);
        when(remote.tryReserveOrderCoupon(any())).thenThrow(original);
        MarketingProviderImpl provider = new MarketingProviderImpl();
        ReflectionTestUtils.setField(provider, "marketingService", remote);

        AppException actual = assertThrows(AppException.class,
                () -> provider.tryReserveOrderCoupon(11L, 12L, 13L, 14L, 1000L, 100L));
        assertSame(original, actual);
    }

    @Test
    void teamFullIsPropagatedUnchanged() {
        IGroupBuyService remote = mock(IGroupBuyService.class);
        AppException original = new AppException("1002", "team full", ErrorCategory.CONFLICT);
        when(remote.tryReserveGroupSeat(any())).thenThrow(original);
        GroupBuyProviderImpl provider = new GroupBuyProviderImpl();
        ReflectionTestUtils.setField(provider, "groupBuyService", remote);

        AppException actual = assertThrows(AppException.class,
                () -> provider.tryReserveGroupSeat(11L, 12L, 13L, 14L,
                        "JOIN_TEAM", 15L, null, 900L));
        assertSame(original, actual);
    }
}
