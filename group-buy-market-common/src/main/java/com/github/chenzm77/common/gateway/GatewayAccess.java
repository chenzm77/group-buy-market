package com.github.chenzm77.common.gateway;

/** 访问要求不是第三种身份；项目身份仍是 USER / ADMIN。 */
public enum GatewayAccess {
    /** 可匿名访问；有有效 Session 时也可以传递可信用户上下文。 */
    PUBLIC,
    /** 已登录的 USER 或 ADMIN；业务数据的归属仍由服务校验。 */
    LOGIN,
    /** 已登录且 Session 的 role 为 ADMIN。 */
    ADMIN
}
