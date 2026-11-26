package com.github.chenzm77.user.infrastructure.adapter.acl;

import com.github.chenzm77.auth.api.IAuthService;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import com.github.chenzm77.user.domain.user.acl.AccountBanSynchronizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Supplier;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    AccountBanSynchronizer accountBanSynchronizer(VersionedDubboReferences references) {
        Supplier<IAuthService> authService = references.bind("group-buy-market-auth",
                "1.0.0",
                IAuthService.class);
        return userId -> authService.get().recordAccountBan(userId);
    }
}
