package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.order.app.process.exception.OrderCreationBusinessException;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.types.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** ACL 是远端错误语义进入创建编排器的唯一翻译边界。 */
class ParticipantAclExceptionTranslationTest {

    @Test
    void inventoryBusinessErrorBecomesTypedTerminalFailure() {
        IInventoryService remote = mock(IInventoryService.class);
        when(remote.tryReserveOrderInventory(any())).thenThrow(
                new com.github.chenzm77.inventory.types.exception.AppException(
                        com.github.chenzm77.inventory.types.enums.ResponseCode.STOCK_INSUFFICIENT));
        InventoryProviderImpl provider = new InventoryProviderImpl();
        ReflectionTestUtils.setField(provider, "inventoryService", remote);

        OrderCreationBusinessException error = assertThrows(OrderCreationBusinessException.class,
                () -> provider.tryReserveOrderInventory(11L, 21L, null,
                        Collections.singletonList(InventoryProvider.InventoryItem.builder()
                                .skuId(31L).quantity(1).build())));

        assertEquals(com.github.chenzm77.order.types.enums.ResponseCode.STOCK_INSUFFICIENT.getCode(),
                error.getCode());
    }

    @Test
    void inventoryUnknownSystemErrorRemainsTechnical() {
        IInventoryService remote = mock(IInventoryService.class);
        when(remote.tryReserveOrderInventory(any())).thenThrow(
                new com.github.chenzm77.inventory.types.exception.AppException(
                        com.github.chenzm77.inventory.types.enums.ResponseCode.SYSTEM_INTERNAL_ERROR));
        InventoryProviderImpl provider = new InventoryProviderImpl();
        ReflectionTestUtils.setField(provider, "inventoryService", remote);

        AppException error = assertThrows(AppException.class,
                () -> provider.tryReserveOrderInventory(11L, 21L, null,
                        Collections.singletonList(InventoryProvider.InventoryItem.builder()
                                .skuId(31L).quantity(1).build())));

        if (error instanceof OrderCreationBusinessException) {
            throw new AssertionError("系统错误不能触发确定性 ABORT");
        }
    }

    @Test
    void couponConflictBecomesTypedTerminalFailure() {
        IMarketingService remote = mock(IMarketingService.class);
        when(remote.tryReserveOrderCoupon(any())).thenThrow(
                new com.github.chenzm77.marketing.types.exception.AppException(
                        com.github.chenzm77.marketing.types.enums.ResponseCode.COUPON_RESERVATION_CONFLICT
                                .getCode(), "conflict"));
        MarketingProviderImpl provider = new MarketingProviderImpl();
        ReflectionTestUtils.setField(provider, "marketingService", remote);

        assertThrows(OrderCreationBusinessException.class,
                () -> provider.tryReserveOrderCoupon(11L, 12L, 13L, 14L, 1000L, 100L));
    }

    @Test
    void teamFullBecomesTypedTerminalFailure() {
        IGroupBuyService remote = mock(IGroupBuyService.class);
        when(remote.tryReserveGroupSeat(any())).thenThrow(
                new com.github.chenzm77.groupbuy.types.exception.AppException(
                        com.github.chenzm77.groupbuy.types.enums.ResponseCode.TEAM_FULL));
        GroupBuyProviderImpl provider = new GroupBuyProviderImpl();
        ReflectionTestUtils.setField(provider, "groupBuyService", remote);

        assertThrows(OrderCreationBusinessException.class,
                () -> provider.tryReserveGroupSeat(11L, 12L, 13L, 14L,
                        "JOIN_TEAM", 15L, null, 900L));
    }
}
