package com.github.chenzm77.media.app.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "aliyun.oss")
public class OssProperties {
    private String endpoint;
    private String region;
    private String accessKeyId;
    private String accessKeySecret;
    private String publicBucketName;
    private String privateBucketName;
    private String publicBaseUrl;
    private long uploadUrlTtlSeconds = 600L;
    private long downloadUrlTtlSeconds = 300L;
}