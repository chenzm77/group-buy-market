package com.github.chenzm77.groupbuy.api;

import com.github.chenzm77.groupbuy.api.dto.*;

/** GroupBuy RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IGroupBuyService {

    ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request);

    OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request);

    void bindOrder(BindGroupOrderCommandDTO request);

    void memberPaid(GroupMemberPaidCommandDTO request);

    void cancelMember(CancelGroupMemberCommandDTO request);

    void refundMember(RefundGroupMemberCommandDTO request);

    void closeTimeoutTeam(CloseTimeoutTeamCommandDTO request);
}
