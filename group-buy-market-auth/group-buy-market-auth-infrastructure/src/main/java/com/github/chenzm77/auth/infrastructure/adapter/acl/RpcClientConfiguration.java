package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.rpc.traffic.RpcTrafficRouter;
import com.github.chenzm77.user.api.v1_0_0.IUserService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;

/** 每个端口登记其支持的下游契约，业务注入的端口在调用时选版。 */
@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    @Primary
    UserProfileProvider userProfileProvider(RpcTrafficRouter router, UserServiceProfileProvider v1_0_0) {
        RpcTrafficRouter.Target<UserProfileProvider> target = router.bind("group-buy-market-user",
                IUserService.VERSION, Map.of(IUserService.VERSION, v1_0_0));
        return new UserProfileProvider() {

            @Override
            public UserPrincipal findByPhone(PhoneNumber phoneNumber) {
                return target.current().findByPhone(phoneNumber);
            }

            @Override
            public UserPrincipal findById(Long userId) {
                return target.current().findById(userId);
            }

            @Override
            public UserPrincipal createByPhone(PhoneNumber phoneNumber) {
                return target.current().createByPhone(phoneNumber);
            }
        };
    }
}
