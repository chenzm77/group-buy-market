package com.github.chenzm77.common.gateway;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 只标在公开 RPC 接口的方法上；没有注解的方法不向 HTTP 网关开放。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface GatewayApi {
    String host() default "";
    String path();
    GatewayHttpMethod method();
    GatewayAccess access();
    /** Dubbo 调用预算，0 继承网关默认超时。 */
    int timeoutMs() default 0;
    String requestAdapter() default "single-dto.v1";
    String responseAdapter() default "json.v1";
    String errorAdapter() default "json-error.v1";
    /** 仅用于必须在通用鉴权通过后、请求参数解析前执行的插件。 */
    GatewayPlugin[] afterAuthorize() default {};
    GatewayPlugin[] beforeInvoke() default {};
    GatewayPlugin[] responsePlugins() default {};
}
