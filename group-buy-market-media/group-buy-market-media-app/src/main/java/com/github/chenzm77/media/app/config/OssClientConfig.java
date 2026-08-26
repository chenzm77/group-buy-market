package com.github.chenzm77.media.app.config;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OssClientConfig {

    @Bean(destroyMethod = "shutdown")
    public OSS ossClient(OssProperties properties) {
        ClientBuilderConfiguration configuration = new ClientBuilderConfiguration();
        configuration.setSignatureVersion(SignVersion.V4);
        return OSSClientBuilder.create()
            .endpoint(properties.getEndpoint())
            .credentialsProvider(new DefaultCredentialProvider(
                properties.getAccessKeyId(), properties.getAccessKeySecret()))
            .clientConfiguration(configuration)
            .region(properties.getRegion())
            .build();
    }
}