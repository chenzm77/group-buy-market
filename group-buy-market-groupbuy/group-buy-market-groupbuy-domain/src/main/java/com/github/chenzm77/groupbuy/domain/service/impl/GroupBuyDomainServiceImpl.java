package com.github.chenzm77.groupbuy.domain.service.impl;

import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.service.model.MemberReleaseResult;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class GroupBuyDomainServiceImpl implements GroupBuyDomainService {

    @Resource
    private TeamRepository teamRepository;

    @Override
    public List<Long> findExpiredTeamIds(long nowSeconds) {
        return teamRepository.findTimeoutTeams(nowSeconds).stream()
                .map(GroupTeam::getId)
                .collect(Collectors.toList());
    }

    @Override
    public GroupTeam memberPaid(Long teamMemberId) {
        TeamMember member = teamRepository.findMemberByIdForUpdate(teamMemberId);
        if (member == null) throw new AppException(ResponseCode.MEMBER_NOT_FOUND.getCode(), ResponseCode.MEMBER_NOT_FOUND.getInfo());
        if (Constants.MemberStatus.GROUPING.equals(member.getStatus())
                || Constants.MemberStatus.GROUP_SUCCESS.equals(member.getStatus())) {
            return null;
        }
        if (!Constants.MemberStatus.WAIT_PAY.equals(member.getStatus())) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "只有 WAIT_PAY 成员可以支付，当前=" + member.getStatus());
        }
        if (teamRepository.casUpdateMemberStatus(member.getId(), member.getOrderId(),
                Constants.MemberStatus.WAIT_PAY, Constants.MemberStatus.GROUPING,
                member.getVersion()) != 1) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(), "成员支付 CAS 失败");
        }

        GroupTeam team = teamRepository.findByIdWithMembers(member.getTeamId());
        if (team == null) throw new AppException(ResponseCode.TEAM_NOT_FOUND.getCode(), ResponseCode.TEAM_NOT_FOUND.getInfo());

        if (teamRepository.casMemberPaid(team.getId(), team.getTargetCount()) != 1) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(), "团支付计数 CAS 失败");
        }
        team = teamRepository.findByIdWithMembers(member.getTeamId()); // 刷新

        if (team.isSuccess()) {
            teamRepository.batchUpdateMemberStatus(team.getId(), Constants.MemberStatus.GROUPING, Constants.MemberStatus.GROUP_SUCCESS);
        }
        return team;
    }

    @Override
    public MemberReleaseResult cancelMember(Long teamMemberId) {
        TeamMember member = teamRepository.findMemberByIdForUpdate(teamMemberId);
        if (member == null || Constants.MemberStatus.CANCELED.equals(member.getStatus())) return null;
        if (!Constants.MemberStatus.WAIT_PAY.equals(member.getStatus())) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "只有 WAIT_PAY 成员可以取消，当前=" + member.getStatus());
        }
        if (teamRepository.casUpdateMemberStatus(member.getId(), member.getOrderId(),
                Constants.MemberStatus.WAIT_PAY, Constants.MemberStatus.CANCELED,
                member.getVersion()) != 1) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(), "成员取消 CAS 失败");
        }
        if (teamRepository.releaseSeat(member.getTeamId()) != 1) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(), "取消成员归还团位失败");
        }
        GroupTeam team = teamRepository.findById(member.getTeamId());
        return team == null ? null : new MemberReleaseResult(team, member,
                Constants.MemberStatus.WAIT_PAY, "ORDER_CANCELLED", true);
    }

    @Override
    public MemberReleaseResult refundMember(String refundId, Long teamMemberId) {
        TeamMember member = teamRepository.findMemberByIdForUpdate(teamMemberId);
        if (member == null || Constants.MemberStatus.REFUNDED.equals(member.getStatus())) return null;
        String fromStatus = member.getStatus();
        if (!Constants.MemberStatus.GROUPING.equals(fromStatus)
                && !Constants.MemberStatus.GROUP_SUCCESS.equals(fromStatus)) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "只有已支付成员可以退款，当前=" + fromStatus);
        }
        if (teamRepository.casUpdateMemberStatus(member.getId(), member.getOrderId(), fromStatus,
                Constants.MemberStatus.REFUNDED, member.getVersion()) != 1) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(), "成员退款 CAS 失败");
        }

        GroupTeam team = teamRepository.findById(member.getTeamId());
        if (team == null) return null;

        if (team.isSuccess()) {
            if (teamRepository.recordRefundAfterSuccess(team.getId()) != 1) {
                throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(), "成团后退款计数失败");
            }
        } else {
            if (teamRepository.releasePaidSeat(team.getId()) != 1) {
                throw new AppException(ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(), "成团前退款归还团位失败");
            }
            GroupTeam refreshed = teamRepository.findById(team.getId());
            return new MemberReleaseResult(refreshed == null ? team : refreshed, member,
                    fromStatus, "ORDER_REFUNDED:" + refundId, true);
        }
        return new MemberReleaseResult(team, member, fromStatus,
                "ORDER_REFUNDED:" + refundId, false);
    }

    @Override
    public TeamCloseResult closeTimeoutTeam(Long teamId) {
        GroupTeam locked = teamRepository.findByIdForUpdate(teamId);
        if (locked == null || !Constants.TeamStatus.FORMING.equals(locked.getStatus())) return null;
        if (teamRepository.casUpdateStatus(teamId, Constants.TeamStatus.FORMING,
                Constants.TeamStatus.FAILED_TIMEOUT) != 1) return null;

        GroupTeam team = teamRepository.findByIdWithMembers(teamId);
        if (team == null) {
            throw new AppException(ResponseCode.TEAM_NOT_FOUND.getCode(), "关团后无法加载团");
        }

        List<TeamMember> members = team.getMembers();
        List<Long> cancelOrderIds = new ArrayList<>();
        List<Long> refundOrderIds = new ArrayList<>();

        // 2. 按成员状态分类处理
        if (members != null) {
            for (TeamMember member : members) {
                String status = member.getStatus();
                if (Constants.MemberStatus.PENDING_ORDER.equals(status)) {
                    // 只占了位没下单 → 标记取消，释放占位
                    member.cancel();
                    teamRepository.updateMemberStatus(member.getId(), member.getStatus());

                } else if (Constants.MemberStatus.WAIT_PAY.equals(status)) {
                    // 下了单没付钱 → 标记取消，通知订单服务取消订单
                    member.cancel();
                    teamRepository.updateMemberStatus(member.getId(), member.getStatus());
                    if (member.getOrderId() != null) {
                        cancelOrderIds.add(member.getOrderId());
                    }

                } else if (Constants.MemberStatus.GROUPING.equals(status)) {
                    // 付了钱但团没成 → 标记退款，通知订单服务退款
                    member.refund();
                    teamRepository.updateMemberStatus(member.getId(), member.getStatus());
                    if (member.getOrderId() != null) {
                        refundOrderIds.add(member.getOrderId());
                    }

                }
            }
        }

        team.setStatus(Constants.TeamStatus.FAILED_TIMEOUT);
        return new TeamCloseResult(team, cancelOrderIds, refundOrderIds);
    }

}
