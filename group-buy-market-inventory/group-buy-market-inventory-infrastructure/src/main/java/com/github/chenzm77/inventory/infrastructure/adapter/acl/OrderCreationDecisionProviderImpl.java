package com.github.chenzm77.inventory.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.OrderCreationDecisionDTO;

import java.util.function.Supplier;

/** Order 创建决策 ACL：Dubbo 只读查询，不改变租约 */
public class OrderCreationDecisionProviderImpl implements OrderCreationDecisionProvider {

    private final Supplier<IOrderService> selectedOrderService;

    public OrderCreationDecisionProviderImpl(Supplier<IOrderService> selectedOrderService) {
        this.selectedOrderService = selectedOrderService;
    }

    @Override
    public OrderCreationDecision query(Long orderId) {
        OrderCreationDecisionDTO dto = selectedOrderService.get().queryOrderCreationDecision(orderId);
        if (dto == null || !Boolean.TRUE.equals(dto.getFound())) {
            return new OrderCreationDecision(false, null, null, null);
        }
        return new OrderCreationDecision(true, dto.getStatus(),
                dto.getLeaseUntil(), dto.getDecisionDeadline());
    }
}
