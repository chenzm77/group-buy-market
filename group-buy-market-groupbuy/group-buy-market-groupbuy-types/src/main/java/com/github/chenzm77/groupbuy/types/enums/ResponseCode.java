package com.github.chenzm77.groupbuy.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功"),
    SYSTEM_ERROR("0001", "系统异常"),
    INVALID_PARAMETER("0002", "参数非法"),
    TEAM_NOT_FOUND("1001", "团不存在"),
    TEAM_FULL("1002", "团已满"),
    TEAM_EXPIRED("1003", "团已过期"),
    TEAM_NOT_JOINABLE("1004", "团不可加入"),
    MEMBER_NOT_FOUND("2001", "团成员不存在"),
    MEMBER_ALREADY_IN_TEAM("2002", "已在团中"),
    ACTIVITY_NOT_VALID("3001", "活动无效"),
    TEAM_LOCK_FAILED("4001", "团锁失败");

    private final String code;
    private final String info;
}
