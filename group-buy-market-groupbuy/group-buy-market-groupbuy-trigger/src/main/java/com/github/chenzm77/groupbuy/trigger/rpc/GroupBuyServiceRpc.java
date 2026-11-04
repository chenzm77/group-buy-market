package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "2.0.0")
public class GroupBuyServiceRpc implements IGroupBuyService {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        return GroupBuyRpcAssembler.toShopDetail(
                groupBuyApplicationService.serveForShopDetail(request == null ? null : request.getActivityId()));
    }

    // ===== TCC 创建链路 =====
    @Override
    public TryReserveGroupSeatResponseDTO tryReserveGroupSeat(TryReserveGroupSeatRequestDTO request) {
        return GroupBuyRpcAssembler.toReserveResponse(
                groupBuyApplicationService.tryReserveGroupSeat(GroupBuyRpcAssembler.toReserveCommand(request)));
    }

    @Override
    public GroupReservationDTO queryGroupOrderReservation(Long orderId) {
        return GroupBuyRpcAssembler.toReservation(groupBuyApplicationService.queryGroupOrderReservation(orderId));
    }
}
