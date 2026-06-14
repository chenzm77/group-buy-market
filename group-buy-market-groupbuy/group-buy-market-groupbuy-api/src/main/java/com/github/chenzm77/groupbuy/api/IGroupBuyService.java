package com.github.chenzm77.groupbuy.api;

import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.api.response.Response;

public interface IGroupBuyService {

    Response<ShopDetailGroupResponseDTO> serveForShopDetail(ShopDetailGroupRequestDTO request);

    Response<OccupyTeamSeatResponseDTO> occupyTeamSeat(OccupyTeamSeatCommandDTO request);

    Response<Void> bindOrder(BindGroupOrderCommandDTO request);

    Response<Void> memberPaid(GroupMemberPaidCommandDTO request);

    Response<Void> cancelMember(CancelGroupMemberCommandDTO request);

    Response<Void> refundMember(RefundGroupMemberCommandDTO request);

    Response<Void> closeTimeoutTeam(CloseTimeoutTeamCommandDTO request);
}
