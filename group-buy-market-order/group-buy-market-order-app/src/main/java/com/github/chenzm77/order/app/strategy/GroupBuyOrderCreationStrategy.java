package com.github.chenzm77.order.app.strategy;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider.OccupyResult;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 拼团订单负责校验、占团位、绑定团位与补偿团位。 */
@Component
public class GroupBuyOrderCreationStrategy implements OrderCreationStrategy {

    @Resource
    private GroupBuyProvider groupBuyProvider;

    @Override
    public String orderType() {
        return Constants.OrderType.GROUP_BUY;
    }

    @Override
    public void validate(CreateOrderCommandDTO request, PriceQuote quote) {
        if (request.getActivityId() == null) {
            throw invalid("拼团订单必须提供 activityId");
        }
        String action = request.getGroupAction();
        if (!Constants.GroupAction.OPEN_TEAM.equals(action)
                && !Constants.GroupAction.JOIN_TEAM.equals(action)) {
            throw invalid("groupAction 必须是 OPEN_TEAM 或 JOIN_TEAM");
        }
        if (Constants.GroupAction.JOIN_TEAM.equals(action) && request.getTeamId() == null) {
            throw invalid("参团必须提供 teamId");
        }
        if (Constants.GroupAction.OPEN_TEAM.equals(action)
                && (quote.getGroupSize() == null || quote.getGroupSize() <= 0)) {
            throw new AppException(ResponseCode.ACTIVITY_INVALID.getCode(), "活动未配置有效成团人数");
        }
    }

    @Override
    public OccupyResult reserveGroup(CreateOrderCommandDTO request, Long userId, PriceQuote quote) {
        Integer targetCount = Constants.GroupAction.OPEN_TEAM.equals(request.getGroupAction())
                ? quote.getGroupSize() : null;
        return groupBuyProvider.occupyTeamSeat(
                request.getRequestId(), userId, request.getActivityId(), request.getSkuId(),
                request.getGroupAction(), request.getTeamId(), targetCount, 900L);
    }

    @Override
    public void bindGroup(String requestId, Long orderId) {
        groupBuyProvider.bindGroupOrder(requestId, orderId);
    }

    @Override
    public void compensateGroup(String requestId, String reason) {
        groupBuyProvider.cancelGroupReservation(requestId, reason);
    }

    private AppException invalid(String message) {
        return new AppException(ResponseCode.INVALID_PARAMETER.getCode(), message);
    }
}
