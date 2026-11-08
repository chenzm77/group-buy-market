package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import jakarta.annotation.Resource;

@DubboService(version = "2.0.0")
public class GroupBuyServiceRpc implements IGroupBuyService {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        return groupBuyApplicationService.serveForShopDetail(request);
    }

    // ===== TCC 创建链路 =====
    @Override
    public TryReserveGroupSeatResponseDTO tryReserveGroupSeat(TryReserveGroupSeatRequestDTO request) {
        return groupBuyApplicationService.tryReserveGroupSeat(request);
    }

    @Override
    public GroupReservationDTO queryGroupOrderReservation(Long orderId) {
        return groupBuyApplicationService.queryGroupOrderReservation(orderId);
    }

}
