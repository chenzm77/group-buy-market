package com.github.chenzm77.groupbuy.types.enums;

import com.github.chenzm77.common.enums.ErrorCategory;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功", ErrorCategory.SUCCESS),
    SYSTEM_ERROR("0001", "系统异常", ErrorCategory.INTERNAL),
    INVALID_PARAMETER("0002", "参数非法", ErrorCategory.INVALID_ARGUMENT),

    TEAM_NOT_FOUND("1001", "团不存在", ErrorCategory.NOT_FOUND),
    TEAM_FULL("1002", "团已满", ErrorCategory.CONFLICT),
    TEAM_EXPIRED("1003", "团已过期", ErrorCategory.CONFLICT),
    TEAM_NOT_JOINABLE("1004", "团不可加入", ErrorCategory.CONFLICT),
    MEMBER_NOT_FOUND("2001", "团成员不存在", ErrorCategory.NOT_FOUND),
    MEMBER_ALREADY_IN_TEAM("2002", "已在团中", ErrorCategory.CONFLICT),
    ACTIVITY_NOT_VALID("3001", "活动无效", ErrorCategory.CONFLICT),
    TEAM_LOCK_FAILED("4001", "团锁失败", ErrorCategory.CONFLICT),
    GROUP_RESERVATION_CONFLICT("4002", "拼团预留冲突（同一 orderId 不同参数）", ErrorCategory.CONFLICT),
    GROUP_RESERVATION_STATUS_INVALID("4003", "拼团预留状态非法", ErrorCategory.CONFLICT),
    ORDER_CREATION_PROTOCOL_CONFLICT("4004", "创建决策协议冲突（团已确认/成团，不能按创建失败处理）", ErrorCategory.CONFLICT),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常", ErrorCategory.INTERNAL),
    DB_QUERY_TIMEOUT("501", "数据库查询超时", ErrorCategory.UNAVAILABLE),
    RPC_TIMEOUT("502", "依赖服务响应超时", ErrorCategory.UNAVAILABLE),
    RPC_UNAVAILABLE("504", "依赖服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙", ErrorCategory.UNAVAILABLE),
    DUPLICATE_KEY("409", "数据已存在", ErrorCategory.CONFLICT);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
