package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "2.0.0")
public class GroupBuyServiceRpc implements IGroupBuyService {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        return groupBuyApplicationService.serveForShopDetail(request);
    }

    @Override
    public OccupyTeamSeatResponseDTO reserveTeamSeat(OccupyTeamSeatCommandDTO request) {
        return groupBuyApplicationService.occupyTeamSeat(request);
    }

    @Override
    public void bindGroupOrder(BindGroupOrderRequestDTO request) {
        groupBuyApplicationService.bindGroupOrder(request);
    }

    @Override
    public void cancelGroupReservation(CancelGroupReservationRequestDTO request) {
        groupBuyApplicationService.cancelGroupReservation(request);
    }

    @Override
    public GroupReservationDTO queryGroupReservation(QueryGroupReservationRequestDTO request) {
        return groupBuyApplicationService.queryGroupReservation(request);
    }

    @Override
    public OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request) {
        return groupBuyApplicationService.occupyTeamSeat(request);
    }

    @Override
    public void bindOrder(BindGroupOrderCommandDTO request) {
        groupBuyApplicationService.bindOrder(request);
    }
}
