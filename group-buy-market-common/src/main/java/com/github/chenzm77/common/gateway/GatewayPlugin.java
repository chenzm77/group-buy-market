package com.github.chenzm77.common.gateway;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 声明已安装组件及其 JSON 参数，不承载可执行代码。 */
@Retention(RetentionPolicy.RUNTIME)
@Target({})
public @interface GatewayPlugin {
    String name();
    String config() default "{}";
}
