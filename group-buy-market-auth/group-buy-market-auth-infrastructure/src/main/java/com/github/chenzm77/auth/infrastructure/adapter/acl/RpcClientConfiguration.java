package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import com.github.chenzm77.user.api.IUserService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    UserProfileProvider userProfileProvider(VersionedDubboReferences references) {
        return new UserServiceProfileProvider(references.bind(
                "group-buy-market-user",
                "1.0.0",
                IUserService.class));
    }
}
