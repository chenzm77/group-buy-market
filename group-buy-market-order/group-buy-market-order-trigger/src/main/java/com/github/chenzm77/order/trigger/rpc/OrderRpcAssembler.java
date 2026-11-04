package com.github.chenzm77.order.trigger.rpc;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.api.dto.OrderCreationDecisionDTO;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.OrderItemDTO;
import com.github.chenzm77.order.app.model.command.CreateOrderCommand;
import com.github.chenzm77.order.app.model.command.CreateOrderItem;
import com.github.chenzm77.order.app.model.result.CreateOrderResult;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.entity.OrderItem;

import java.util.ArrayList;
import java.util.List;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class OrderRpcAssembler {

    private OrderRpcAssembler() {
    }

    static OrderDTO toOrderDTO(Order o) {
        return OrderDTO.builder()
                .orderId(o.getId()).orderNo(o.getOrderNo()).requestId(o.getRequestId()).userId(o.getUserId())
                .orderType(o.getOrderType()).spuId(o.getSpuId()).skuId(o.getSkuId())
                .activityId(o.getActivityId()).teamId(o.getTeamId()).teamMemberId(o.getTeamMemberId())
                .quantity(o.getQuantity()).amount(o.getAmount())
                .payableAmount(o.getPayableAmount()).originalAmount(o.getOriginalAmount())
                .activityDiscountAmount(o.getActivityDiscountAmount()).couponDiscountAmount(o.getCouponDiscountAmount())
                .addressId(o.getAddressId())
                .status(o.getStatus()).createTime(o.getCreateTime()).updateTime(o.getUpdateTime())
                .build();
    }

    static OrderDTO toOrderDTOWithItems(Order o) {
        OrderDTO dto = toOrderDTO(o);
        if (o.getItems() != null) {
            List<OrderItemDTO> itemDtos = new ArrayList<>();
            for (OrderItem it : o.getItems()) {
                itemDtos.add(OrderItemDTO.builder()
                        .skuId(it.getSkuId()).quantity(it.getQuantity())
                        .originalUnitPrice(it.getOriginalUnitPrice()).dealUnitPrice(it.getDealUnitPrice())
                        .originalSubtotal(it.getOriginalSubtotal())
                        .activityDiscountSubtotal(it.getActivityDiscountSubtotal())
                        .dealSubtotal(it.getDealSubtotal()).build());
            }
            dto.setItems(itemDtos);
        }
        return dto;
    }

    static OrderCreationDecisionDTO toDecision(Long orderId, OrderCreationProcessState p) {
        if (p == null) {
            return OrderCreationDecisionDTO.builder().found(false).orderId(orderId).build();
        }
        return OrderCreationDecisionDTO.builder()
                .found(true).orderId(orderId).status(p.getStatus())
                .leaseUntil(p.getLeaseUntil()).decisionDeadline(p.getDecisionDeadline())
                .updateTime(p.getUpdateTime()).build();
    }

    static CreateOrderCommand toCreateCommand(CreateOrderCommandDTO request) {
        if (request == null) return null;
        return CreateOrderCommand.builder().requestId(request.getRequestId()).spuId(request.getSpuId())
                .items(request.getItems() == null ? null : request.getItems().stream()
                        .map(item -> item == null ? null : CreateOrderItem.builder()
                                .skuId(item.getSkuId()).quantity(item.getQuantity()).build())
                        .collect(java.util.stream.Collectors.toList()))
                .expectedPayableAmount(request.getExpectedPayableAmount()).addressId(request.getAddressId())
                .orderType(request.getOrderType()).activityId(request.getActivityId()).teamId(request.getTeamId())
                .groupAction(request.getGroupAction()).userCouponId(request.getUserCouponId()).build();
    }

    static CreateOrderResponseDTO toCreateResponse(CreateOrderResult result) {
        return CreateOrderResponseDTO.builder().orderId(result.getOrderId()).orderNo(result.getOrderNo())
                .requestId(result.getRequestId()).orderType(result.getOrderType()).status(result.getStatus()).build();
    }
}

