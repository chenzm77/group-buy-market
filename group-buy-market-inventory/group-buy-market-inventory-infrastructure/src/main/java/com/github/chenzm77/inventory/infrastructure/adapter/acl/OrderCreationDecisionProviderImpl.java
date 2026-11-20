package com.github.chenzm77.inventory.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.order.api.v1_0_0.IOrderService;
import com.github.chenzm77.order.api.v1_0_0.dto.OrderCreationDecisionDTO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

/** Order 创建决策 ACL：Dubbo 只读查询，不改变租约 */
@Component
public class OrderCreationDecisionProviderImpl implements OrderCreationDecisionProvider {

    @DubboReference(version = IOrderService.VERSION, timeout = 3000, retries = 2)
    private IOrderService orderService;

    @Override
    public OrderCreationDecision query(Long orderId) {
        OrderCreationDecisionDTO dto = orderService.queryOrderCreationDecision(orderId);
        if (dto == null || !Boolean.TRUE.equals(dto.getFound())) {
            return new OrderCreationDecision(false, null, null, null);
        }
        return new OrderCreationDecision(true, dto.getStatus(),
                dto.getLeaseUntil(), dto.getDecisionDeadline());
    }
}
