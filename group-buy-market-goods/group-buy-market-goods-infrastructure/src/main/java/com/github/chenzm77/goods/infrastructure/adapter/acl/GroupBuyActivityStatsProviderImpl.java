package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.goods.domain.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyTeamBrief;
import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupRequestDTO;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO;
import com.github.chenzm77.groupbuy.api.dto.TeamDTO;
import io.opentelemetry.context.Context;
import org.apache.dubbo.rpc.RpcContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class GroupBuyActivityStatsProviderImpl implements GroupBuyActivityStatsProvider {

    private static final Logger log = LoggerFactory.getLogger(GroupBuyActivityStatsProviderImpl.class);

    private final Supplier<IGroupBuyService> selectedGroupBuyService;

    public GroupBuyActivityStatsProviderImpl(Supplier<IGroupBuyService> selectedGroupBuyService) {
        this.selectedGroupBuyService = selectedGroupBuyService;
    }

    @Override
    public CompletableFuture<GroupBuyShopDetail> queryShopDetailAsync(Long activityId) {
        if (activityId == null) {
            return CompletableFuture.completedFuture(null);
        }
        Context requestContext = Context.current();
        CompletableFuture<ShopDetailGroupResponseDTO> response;
        try {
            IGroupBuyService groupBuyService = selectedGroupBuyService.get();
            response = RpcContext.getServiceContext().asyncCall(() -> groupBuyService.serveForShopDetail(
                    ShopDetailGroupRequestDTO.builder().activityId(activityId).build()));
        } catch (RuntimeException error) {
            response = CompletableFuture.failedFuture(error);
        }
        return response.thenApply(requestContext.wrapFunction(this::toDomain))
                .exceptionally(requestContext.wrapFunction(error -> {
                    // groupbuy-service 不可用时降级，商品基础详情正常返回。
                    log.warn("Failed to query group-buy shop detail, activityId={}", activityId, error);
                    return null;
                }));
    }

    private GroupBuyShopDetail toDomain(ShopDetailGroupResponseDTO response) {
        if (response == null) {
            return null;
        }
        return GroupBuyShopDetail.builder()
                .activityId(response.getActivityId())
                .spuId(response.getSpuId())
                .successTeamCount(response.getSuccessTeamCount())
                .activeTeamCount(response.getActiveTeamCount())
                .successMemberCount(response.getSuccessMemberCount())
                .joinedMemberCount(response.getJoinedMemberCount())
                .topWaitingTeams(toDomainTeams(response.getTopWaitingTeams()))
                .build();
    }

    private List<GroupBuyTeamBrief> toDomainTeams(List<TeamDTO> teamDTOs) {
        if (teamDTOs == null) {
            return Collections.emptyList();
        }
        return teamDTOs.stream()
                .map(t -> GroupBuyTeamBrief.builder()
                        .teamId(t.getTeamId())
                        .activityId(t.getActivityId())
                        .skuId(t.getSkuId())
                        .leaderUserId(t.getLeaderUserId())
                        .targetCount(t.getTargetCount())
                        .lockedCount(t.getLockedCount())
                        .paidCount(t.getPaidCount())
                        .remainingCount(t.getRemainingCount())
                        .status(t.getStatus())
                        .expireTime(t.getExpireTime())
                        .build())
                .collect(Collectors.toList());
    }
}
