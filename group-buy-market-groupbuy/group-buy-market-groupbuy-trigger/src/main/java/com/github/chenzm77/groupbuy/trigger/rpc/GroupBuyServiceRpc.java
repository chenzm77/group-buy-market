package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class GroupBuyServiceRpc implements IGroupBuyService {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        return groupBuyApplicationService.serveForShopDetail(request);
    }

    @Override
    public OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request) {
        return groupBuyApplicationService.occupyTeamSeat(request);
    }

    @Override
    public void bindOrder(BindGroupOrderCommandDTO request) {
        groupBuyApplicationService.bindOrder(request);
    }

    @Override
    public void memberPaid(GroupMemberPaidCommandDTO request) {
        groupBuyApplicationService.memberPaid(request);
    }

    @Override
    public void cancelMember(CancelGroupMemberCommandDTO request) {
        groupBuyApplicationService.cancelMember(request);
    }

    @Override
    public void refundMember(RefundGroupMemberCommandDTO request) {
        groupBuyApplicationService.refundMember(request);
    }

    @Override
    public void closeTimeoutTeam(CloseTimeoutTeamCommandDTO request) {
        groupBuyApplicationService.closeTimeoutTeam(request);
    }
}