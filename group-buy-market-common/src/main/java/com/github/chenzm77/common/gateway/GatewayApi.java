package com.github.chenzm77.common.gateway;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 只标在公开 RPC 接口的方法上；没有注解的方法不向 HTTP 网关开放。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface GatewayApi {
    String path();
    GatewayHttpMethod method();
    GatewayAccess access();
    String requestAdapter() default "single-dto.v1";
    String responseAdapter() default "json.v1";
    String errorAdapter() default "json-error.v1";
    GatewayPlugin[] accessPlugins() default {};
    GatewayPlugin[] beforeInvoke() default {};
    GatewayPlugin[] responsePlugins() default {};
}
