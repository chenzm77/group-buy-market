package com.github.chenzm77.auth.infrastructure.adapter.acl;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.rpc.traffic.RpcTrafficAutoConfiguration;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.user.api.dto.UserResponseDTO;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserRpcReleaseRoutingTest {
    private static final String USER = "group-buy-market-user";
    private static final String EMPTY = "{\"schemaVersion\":2,\"services\":{}}";
    private static final String CANARY = """
            {"schemaVersion":2,"services":{"group-buy-market-user":{"defaultVersion":"1.0.0",
            "canary":{"version":"1.1.0","percentage":0,"userIds":["42"]}}}}
            """;

    @Configuration(proxyBeanMethods = false)
    @EnableDubbo(scanBasePackages = "com.github.chenzm77.auth.infrastructure.adapter.acl")
    static class DubboConsumer {}

    @Test
    void runningAuthCanCallANewCompatibleUserReleaseAndRollBack() throws Exception {
        var framework = new FrameworkModel();
        var provider = DubboBootstrap.newInstance(framework);
        var manager = mock(NacosConfigManager.class);
        var nacos = mock(ConfigService.class);
        when(manager.getConfigService()).thenReturn(nacos);
        when(nacos.getConfigAndSignListener(anyString(), anyString(), anyLong(), any())).thenReturn(EMPTY);
        String directAddressKey = IUserService.class.getName();
        String previousAddress = System.getProperty(directAddressKey);
        try {
            var protocol = new ProtocolConfig("dubbo", -1);
            protocol.setHost("127.0.0.1");
            protocol.setSerialization("hessian2");
            var stable = userRelease("1.0.0");
            provider.application(new ApplicationConfig(USER)).registry(new RegistryConfig("N/A"))
                    .protocol(protocol).service(stable).start();
            int port = stable.getExportedUrls().getFirst().getPort();
            System.setProperty(directAddressKey, "dubbo://127.0.0.1:" + port);

            new ApplicationContextRunner().withUserConfiguration(DubboConsumer.class, RpcClientConfiguration.class)
                    .withConfiguration(AutoConfigurations.of(RpcTrafficAutoConfiguration.class))
                    .withPropertyValues("spring.application.name=group-buy-market-auth",
                            "dubbo.application.name=group-buy-market-auth", "dubbo.registry.address=N/A",
                            "dubbo.consumer.retries=0")
                    .withBean(NacosConfigManager.class, () -> manager)
                    .run(context -> {
                        var users = context.getBean(UserProfileProvider.class);
                        var references = context.getBean(VersionedDubboReferences.class)
                                .bind(USER, "1.0.0", IUserService.class);
                        var listener = ArgumentCaptor.forClass(Listener.class);
                        verify(nacos).getConfigAndSignListener(anyString(), anyString(), anyLong(), listener.capture());

                        assertThat(query(users, "42")).isEqualTo("1.0.0");
                        var stableProxy = references.get();
                        var candidate = userRelease("1.1.0");
                        provider.service(candidate);
                        candidate.export();
                        listener.getValue().receiveConfigInfo(CANARY);
                        assertThat(query(users, "42")).isEqualTo("1.1.0");
                        assertThat(query(users, "43")).isEqualTo("1.0.0");
                        assertThat(query(users, null)).isEqualTo("1.0.0");

                        listener.getValue().receiveConfigInfo("""
                                {"schemaVersion":2,"services":{"group-buy-market-user":{"defaultVersion":"1.1.0"}}}
                                """);
                        assertThat(query(users, null)).isEqualTo("1.1.0");
                        listener.getValue().receiveConfigInfo(CANARY.replace("1.1.0", "1.9.0"));
                        assertThatThrownBy(() -> query(users, "42")).isInstanceOf(RpcException.class);
                        listener.getValue().receiveConfigInfo(EMPTY);
                        assertThat(query(users, "42")).isEqualTo("1.0.0");
                        assertThat(references.get()).isSameAs(stableProxy);
                    });
        } finally {
            RpcContext.removeServerAttachment();
            if (previousAddress == null) {
                System.clearProperty(directAddressKey);
            } else {
                System.setProperty(directAddressKey, previousAddress);
            }
            provider.stop();
            framework.destroy();
        }
    }

    private static ServiceConfig<IUserService> userRelease(String version) {
        var impl = mock(IUserService.class);
        when(impl.queryUserById(7L)).thenReturn(UserResponseDTO.builder().id(7L).nickname(version).build());
        var service = new ServiceConfig<IUserService>();
        service.setInterface(IUserService.class);
        service.setRef(impl);
        service.setVersion(version);
        service.setScope("remote");
        return service;
    }

    private static String query(UserProfileProvider users, String callerId) {
        RpcContext.removeServerAttachment();
        if (callerId != null) {
            RpcContext.getServerAttachment().setAttachment("x-gbm-user-id", callerId);
        }
        return users.findById(7L).getNickname();
    }
}
