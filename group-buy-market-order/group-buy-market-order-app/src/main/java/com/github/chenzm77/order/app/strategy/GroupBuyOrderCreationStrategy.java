package com.github.chenzm77.order.app.strategy;

import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.acl.GroupBuyProvider;
import com.github.chenzm77.order.app.acl.GroupBuyProvider.GroupTryResult;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

import java.util.concurrent.CompletableFuture;

/** 拼团订单只表达普通单与拼团单在创建 TCC 中的真实差异。 */
@Component
public class GroupBuyOrderCreationStrategy implements OrderCreationStrategy {

    @Resource
    private GroupBuyProvider groupBuyProvider;

    @Override
    public String orderType() {
        return Constants.OrderType.GROUP_BUY;
    }

    @Override
    public void validate(NormalizedOrderRequest request, PriceQuote quote) {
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
            throw new AppException(
                    ResponseCode.ACTIVITY_INVALID.getCode(),
                    "活动未配置有效成团人数",
                    ResponseCode.ACTIVITY_INVALID.getCategory());
        }
    }

    @Override
    public CompletableFuture<GroupTryResult> tryReserveGroupAsync(
            Long orderId, NormalizedOrderRequest request, PriceQuote quote) {
        Integer targetCount = Constants.GroupAction.OPEN_TEAM
                .equals(request.getGroupAction()) ? quote.getGroupSize() : null;
        return groupBuyProvider.tryReserveGroupSeatAsync(orderId, request.getUserId(), request.getSpuId(),
                request.getActivityId(), request.getGroupAction(), request.getTeamId(), targetCount, 900L);
    }

    private AppException invalid(String message) {
        return new AppException(
                ResponseCode.INVALID_PARAMETER.getCode(),
                message,
                ResponseCode.INVALID_PARAMETER.getCategory());
    }
}
