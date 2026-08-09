package com.github.chenzm77.groupbuy.types.common;

public class Constants {

    public static class RedisKey {
        public static final String ACTIVITY_TEAM_RANK = "activity:team:rank:";
        public static final String TEAM_INFO_PREFIX = "groupbuy:team:";
        public static final String TEAM_LOCK_PREFIX = "groupbuy:team:lock:";
    }

    public static class MqTopic {
        // ===== v2.1 目标 Topic =====
        public static final String GROUPBUY_COMMAND = "groupbuy.command.topic";
        public static final String GROUPBUY_EVENT = "groupbuy.event.topic";
    }

    public static class MqTag {
        // groupbuy.command.topic
        public static final String MARK_GROUP_MEMBER_PAID = "MarkGroupMemberPaid";
        public static final String CANCEL_GROUP_MEMBER = "CancelGroupMember";
        public static final String REFUND_GROUP_MEMBER = "RefundGroupMember";
        public static final String CLOSE_EXPIRED_TEAM = "CloseExpiredTeam";

        // groupbuy.event.topic
        public static final String TEAM_OPENED = "TeamOpened";
        public static final String TEAM_JOINED = "TeamJoined";
        public static final String TEAM_MEMBER_RELEASED = "TeamMemberReleased";
        public static final String TEAM_SUCCEEDED = "TeamSucceeded";
        public static final String TEAM_CLOSED = "TeamClosed";
    }

    public static class TeamStatus {
        public static final String WAIT_LEADER_ORDER = "WAIT_LEADER_ORDER";
        public static final String FORMING = "FORMING";
        public static final String SUCCESS = "SUCCESS";
        public static final String FAILED_TIMEOUT = "FAILED_TIMEOUT";
        public static final String CANCELED = "CANCELED";
    }

    public static class MemberStatus {
        public static final String PENDING_ORDER = "PENDING_ORDER";
        public static final String WAIT_PAY = "WAIT_PAY";
        public static final String GROUPING = "GROUPING";
        public static final String GROUP_SUCCESS = "GROUP_SUCCESS";
        public static final String CANCELED = "CANCELED";
        public static final String REFUNDED = "REFUNDED";
    }

    public static class MemberRole {
        public static final String LEADER = "LEADER";
        public static final String MEMBER = "MEMBER";
    }
}
