package com.github.chenzm77.rpc.traffic;

import org.apache.dubbo.config.ReferenceConfig;

/** 单个下游引用的 Dubbo 调用配置。未指定的值继承应用的 consumer 配置。 */
public record ReferenceOptions(Boolean check, Integer timeoutMillis, Integer retries) {
    public static final ReferenceOptions DEFAULTS = new ReferenceOptions(null, null, null);
    public static final ReferenceOptions SKIP_PROVIDER_CHECK = new ReferenceOptions(false, null, null);

    public ReferenceOptions withTimeoutAndRetries(int timeoutMillis, int retries) {
        return new ReferenceOptions(check, timeoutMillis, retries);
    }

    void applyTo(ReferenceConfig<?> reference) {
        if (check != null) {
            reference.setCheck(check);
        }
        if (timeoutMillis != null) {
            reference.setTimeout(timeoutMillis);
        }
        if (retries != null) {
            reference.setRetries(retries);
        }
    }
}
