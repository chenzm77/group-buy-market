package com.github.chenzm77.order.trigger.rpc;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.app.model.command.CreateOrderCommand;
import com.github.chenzm77.order.app.model.result.CreateOrderResult;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrderRpcAssemblerTest {
    @Test
    void commandCopiesEveryFieldWithoutNormalizingOrMutatingTheWireRequest() {
        CreateOrderItemDTO item = new CreateOrderItemDTO(20L, 2);
        CreateOrderCommandDTO request = CreateOrderCommandDTO.builder().requestId("req-1").spuId(10L)
                .items(List.of(item)).expectedPayableAmount(880L).addressId(30L).orderType("GROUP_BUY")
                .activityId(40L).teamId(50L).groupAction("JOIN_TEAM").userCouponId(60L).build();

        CreateOrderCommand command = OrderRpcAssembler.toCreateCommand(request);

        assertEquals("req-1", command.getRequestId());
        assertEquals(10L, command.getSpuId());
        assertEquals(880L, command.getExpectedPayableAmount());
        assertEquals(30L, command.getAddressId());
        assertEquals("GROUP_BUY", command.getOrderType());
        assertEquals(40L, command.getActivityId());
        assertEquals(50L, command.getTeamId());
        assertEquals("JOIN_TEAM", command.getGroupAction());
        assertEquals(60L, command.getUserCouponId());
        assertEquals(20L, command.getItems().get(0).getSkuId());
        assertEquals(2, command.getItems().get(0).getQuantity());
        command.getItems().get(0).setQuantity(9);
        assertEquals(2, item.getQuantity());
    }

    @Test
    void invalidInputIsLeftForTheExistingUseCaseValidation() {
        assertNull(OrderRpcAssembler.toCreateCommand(null));
        assertNull(OrderRpcAssembler.toCreateCommand(new CreateOrderCommandDTO()).getItems());
        var request = CreateOrderCommandDTO.builder().items(Arrays.asList((CreateOrderItemDTO) null)).build();
        assertNull(OrderRpcAssembler.toCreateCommand(request).getItems().get(0));
    }

    @Test
    void resultAndMissingDecisionPreserveTheExistingRpcShape() {
        var result = CreateOrderResult.builder().orderId(1L).orderNo("order-1").requestId("req-1")
                .orderType("NORMAL").status("CREATED").build();
        var dto = OrderRpcAssembler.toCreateResponse(result);
        assertEquals(1L, dto.getOrderId());
        assertEquals("order-1", dto.getOrderNo());
        assertEquals("req-1", dto.getRequestId());
        assertEquals("NORMAL", dto.getOrderType());
        assertEquals("CREATED", dto.getStatus());
        var decision = OrderRpcAssembler.toDecision(1L, null);
        assertFalse(decision.getFound());
        assertEquals(1L, decision.getOrderId());
    }
}
