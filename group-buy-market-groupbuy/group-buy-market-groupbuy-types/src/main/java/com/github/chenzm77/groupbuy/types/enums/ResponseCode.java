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
    TEAM_LOCK_FAILED("4001", "团锁失败"),
    GROUP_RESERVATION_CONFLICT("4002", "拼团预留冲突（同一 orderId 不同参数）"),
    GROUP_RESERVATION_STATUS_INVALID("4003", "拼团预留状态非法"),
    ORDER_CREATION_PROTOCOL_CONFLICT("4004", "创建决策协议冲突（团已确认/成团，不能按创建失败处理）"),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常"),
    DB_QUERY_TIMEOUT("501", "数据库查询超时"),
    RPC_TIMEOUT("502", "依赖服务响应超时"),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙"),
    DUPLICATE_KEY("409", "数据已存在");

    private final String code;
    private final String info;
}
