package com.github.chenzm77.common.gateway;

/** 访问要求不是第三种身份；项目身份仍是 USER / ADMIN。 */
public enum GatewayAccess {
    /** 不识别 Session 身份；refresh 等接口仍可有独立的凭证前处理。 */
    PUBLIC,
    /** 允许匿名；提供有效 Session 时识别并透传用户身份。 */
    OPTIONAL_LOGIN,
    /** 已登录的 USER 或 ADMIN；业务数据的归属仍由服务校验。 */
    LOGIN,
    /** 已登录且 Session 的 role 为 ADMIN。 */
    ADMIN
}
