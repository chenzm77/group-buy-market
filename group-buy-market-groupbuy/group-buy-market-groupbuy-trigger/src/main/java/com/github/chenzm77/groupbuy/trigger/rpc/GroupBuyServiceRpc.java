package com.github.chenzm77.groupbuy.trigger.rpc;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.api.response.Response;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboService;

import javax.annotation.Resource;

@DubboService(version = "1.0.0")
public class GroupBuyServiceRpc implements IGroupBuyService {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public Response<ShopDetailGroupResponseDTO> serveForShopDetail(ShopDetailGroupRequestDTO request) {
        try {
            return Response.success(groupBuyApplicationService.serveForShopDetail(request));
        } catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); }
          catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<OccupyTeamSeatResponseDTO> occupyTeamSeat(OccupyTeamSeatCommandDTO request) {
        try {
            return Response.success(groupBuyApplicationService.occupyTeamSeat(request));
        } catch (AppException e) { return Response.fail(e.getCode(), e.getMessage()); }
          catch (Exception e) { return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo()); }
    }

    @Override
    public Response<Void> bindOrder(BindGroupOrderCommandDTO request) {
        return execute(() -> groupBuyApplicationService.bindOrder(request));
    }
    @Override
    public Response<Void> memberPaid(GroupMemberPaidCommandDTO request) {
        return execute(() -> groupBuyApplicationService.memberPaid(request));
    }
    @Override
    public Response<Void> cancelMember(CancelGroupMemberCommandDTO request) {
        return execute(() -> groupBuyApplicationService.cancelMember(request));
    }
    @Override
    public Response<Void> refundMember(RefundGroupMemberCommandDTO request) {
        return execute(() -> groupBuyApplicationService.refundMember(request));
    }
    @Override
    public Response<Void> closeTimeoutTeam(CloseTimeoutTeamCommandDTO request) {
        return execute(() -> groupBuyApplicationService.closeTimeoutTeam(request));
    }

    private Response<Void> execute(Command cmd) {
        try {
            cmd.execute(); return Response.success(null);
        }
        catch (AppException e) {
            return Response.fail(e.getCode(), e.getMessage());
        }
        catch (Exception e) {
            return Response.fail(ResponseCode.SYSTEM_ERROR.getCode(), ResponseCode.SYSTEM_ERROR.getInfo());
        }
    }
    @FunctionalInterface private interface Command {
        void execute();
    }
}
