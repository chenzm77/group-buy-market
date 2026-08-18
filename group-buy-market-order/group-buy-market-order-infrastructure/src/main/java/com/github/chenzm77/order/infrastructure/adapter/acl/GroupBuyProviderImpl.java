package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.app.process.exception.OrderCreationBusinessException;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class GroupBuyProviderImpl implements GroupBuyProvider {

    @DubboReference(version = "2.0.0", check = false, timeout = 3000, retries = 1)
    private IGroupBuyService groupBuyService;

    @Override
    public GroupTryResult tryReserveGroupSeat(Long orderId, Long userId, Long spuId, Long activityId,
                                              String groupAction, Long targetTeamId, Integer targetCount, Long expireSeconds) {
        com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatResponseDTO resp;
        try {
            resp = groupBuyService.tryReserveGroupSeat(
                        com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO.builder()
                                .orderId(orderId).userId(userId).spuId(spuId).activityId(activityId)
                                .groupAction(groupAction).targetTeamId(targetTeamId)
                                .targetCount(targetCount).expireSeconds(expireSeconds).build());
        } catch (com.github.chenzm77.groupbuy.types.exception.AppException e) {
            throw translate(e);
        }
        return GroupTryResult.builder().orderId(resp.getOrderId()).teamId(resp.getTeamId())
                .teamMemberId(resp.getTeamMemberId()).role(resp.getRole()).status(resp.getStatus()).build();
    }

    private AppException translate(com.github.chenzm77.groupbuy.types.exception.AppException e) {
        String code = e.getCode();
        if (com.github.chenzm77.groupbuy.types.enums.ResponseCode.TEAM_FULL.getCode().equals(code)) {
            code = ResponseCode.TEAM_FULL.getCode();
        } else if (com.github.chenzm77.groupbuy.types.enums.ResponseCode.TEAM_NOT_FOUND.getCode().equals(code)
                || com.github.chenzm77.groupbuy.types.enums.ResponseCode.TEAM_EXPIRED.getCode().equals(code)
                || com.github.chenzm77.groupbuy.types.enums.ResponseCode.TEAM_NOT_JOINABLE.getCode().equals(code)
                || com.github.chenzm77.groupbuy.types.enums.ResponseCode.ACTIVITY_NOT_VALID.getCode().equals(code)) {
            code = ResponseCode.ACTIVITY_INVALID.getCode();
        } else if (com.github.chenzm77.groupbuy.types.enums.ResponseCode.GROUP_RESERVATION_CONFLICT
                .getCode().equals(code)) {
            code = "GROUP_RESERVATION_CONFLICT";
        } else if (com.github.chenzm77.groupbuy.types.enums.ResponseCode.INVALID_PARAMETER.getCode().equals(code)) {
            code = ResponseCode.INVALID_PARAMETER.getCode();
        }
        if (ResponseCode.TEAM_FULL.getCode().equals(code)
                || ResponseCode.ACTIVITY_INVALID.getCode().equals(code)
                || "GROUP_RESERVATION_CONFLICT".equals(code)
                || ResponseCode.INVALID_PARAMETER.getCode().equals(code)) {
            return new OrderCreationBusinessException(code, e.getMessage());
        }
        return new AppException(code, e.getMessage());
    }
}
