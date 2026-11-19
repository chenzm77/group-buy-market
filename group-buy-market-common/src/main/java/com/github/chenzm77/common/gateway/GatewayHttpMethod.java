package com.github.chenzm77.common.gateway;

/** OPTIONS 等协议处理由网关自己完成，不映射成业务 RPC。 */
public enum GatewayHttpMethod {
    GET, POST, PUT, PATCH, DELETE, HEAD, OPTIONS
}
