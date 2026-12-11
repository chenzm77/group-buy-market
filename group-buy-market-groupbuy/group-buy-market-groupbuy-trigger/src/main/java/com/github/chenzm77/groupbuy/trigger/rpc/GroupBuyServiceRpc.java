package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.app.service.GroupReservationApplicationService;
import com.github.chenzm77.groupbuy.app.service.GroupBuyQueryApplicationService;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.groupbuy.trigger.Application;

import jakarta.annotation.Resource;

@DubboService(version = Application.SERVICE_VERSION)
public class GroupBuyServiceRpc implements IGroupBuyService {

    @Resource
    private GroupReservationApplicationService reservations;
    @Resource
    private GroupBuyQueryApplicationService queries;

    @Override
    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        return queries.serveForShopDetail(request);
    }

    // ===== TCC 创建链路 =====
    @Override
    public TryReserveGroupSeatResponseDTO tryReserveGroupSeat(TryReserveGroupSeatRequestDTO request) {
        return reservations.tryReserveGroupSeat(request);
    }

    @Override
    public GroupReservationDTO queryGroupOrderReservation(Long orderId) {
        return reservations.queryGroupOrderReservation(orderId);
    }

}
