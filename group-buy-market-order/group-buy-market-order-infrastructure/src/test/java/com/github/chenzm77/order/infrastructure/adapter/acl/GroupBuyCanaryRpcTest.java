package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatResponseDTO;
import com.github.chenzm77.order.app.acl.GroupBuyProvider;
import com.github.chenzm77.rpc.traffic.RpcTrafficAutoConfiguration;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupBuyCanaryRpcTest {
    private static final String SERVICE = "group-buy-market-groupbuy";
    private static final String USER_ID = "x-gbm-user-id";
    private static final String EMPTY = "{\"schemaVersion\":1,\"services\":{}}";

    /** 模拟入口调用订单。订单方法没有 userId 参数，选版取自这一跳真实收到的附件。 */
    public interface OrderEntry {
        String reserve(long orderId);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableDubbo(scanBasePackages = "com.github.chenzm77.order.infrastructure.adapter.acl")
    static class DubboConsumer {}

    @Test
    void orderCallsTwoTypedGroupBuyReleasesOverTcpAndCanRollBackLive() throws Exception {
        var framework = new FrameworkModel();
        var bootstrap = DubboBootstrap.newInstance(framework);
        var stableService = groupBuyRelease("1.0.0", "old");
        var candidateService = groupBuyRelease("1.0.1", "new");
        String addressKey = IGroupBuyService.class.getName();
        String previousAddress = System.getProperty(addressKey);

        ConfigService nacos = mock(ConfigService.class);
        NacosConfigManager manager = mock(NacosConfigManager.class);
        when(manager.getConfigService()).thenReturn(nacos);
        when(nacos.getConfigAndSignListener(anyString(), anyString(), anyLong(), any())).thenReturn(EMPTY);
        try {
            var protocol = new ProtocolConfig("dubbo", -1);
            protocol.setHost("127.0.0.1");
            protocol.setSerialization("hessian2");
            bootstrap.application(new ApplicationConfig(SERVICE)).registry(new RegistryConfig("N/A"))
                    .protocol(protocol).service(stableService).service(candidateService).start();
            int port = stableService.getExportedUrls().getFirst().getPort();
            System.setProperty(addressKey, "dubbo://127.0.0.1:" + port);

            new ApplicationContextRunner().withUserConfiguration(DubboConsumer.class, RpcClientConfiguration.class)
                    .withConfiguration(AutoConfigurations.of(RpcTrafficAutoConfiguration.class))
                    .withPropertyValues("spring.application.name=group-buy-market-order",
                            "dubbo.application.name=group-buy-market-order", "dubbo.registry.address=N/A")
                    .withBean(NacosConfigManager.class, () -> manager)
                    .run(context -> {
                        var groupBuy = context.getBean(GroupBuyProvider.class);
                        var orderService = service(OrderEntry.class, "1.0.0", orderId -> {
                            var reservation = tryGroupSeat(groupBuy, 90);
                            if (orderId == 91) {
                                var rejection = tryGroupSeat(groupBuy, 91);
                                try {
                                    rejection.join();
                                    return "expected rejection";
                                } catch (CompletionException error) {
                                    if (error.getCause() instanceof AppException businessError) {
                                        return reservation.join().getStatus() + "/" + businessError.getCode()
                                                + "/" + businessError.getCategory();
                                    }
                                    throw error;
                                }
                            }
                            return reservation.join().getStatus();
                        });
                        bootstrap.service(orderService);
                        orderService.export();
                        var order = reference(bootstrap, OrderEntry.class, "1.0.0", orderService.getExportedUrls().getFirst().getPort());
                        var listener = ArgumentCaptor.forClass(Listener.class);
                        verify(nacos).getConfigAndSignListener(anyString(), anyString(), anyLong(), listener.capture());
                        assertEquals("old/90/42", reserve(order, "42"));
                        listener.getValue().receiveConfigInfo("""
                                {"schemaVersion":1,"services":{"group-buy-market-groupbuy":{"defaultVersion":"1.0.0",
                                "canary":{"version":"1.0.1","userIds":["42"],"percentage":0}}}}
                                """);
                        assertEquals("new/90/42", reserve(order, "42"));
                        assertEquals("new/90/42/1002/CONFLICT", reserve(order, "42", 91));
                        assertEquals("old/90/43", reserve(order, "43"));
                        assertEquals("old/90/null", reserve(order, null));
                        listener.getValue().receiveConfigInfo(EMPTY);
                        assertEquals("old/90/42", reserve(order, "42"));
                    });
        } finally {
            RpcContext.removeClientAttachment();
            if (previousAddress == null) {
                System.clearProperty(addressKey);
            } else {
                System.setProperty(addressKey, previousAddress);
            }
            bootstrap.stop();
            framework.destroy();
        }
    }

    private static ServiceConfig<IGroupBuyService> groupBuyRelease(String version, String label) {
        IGroupBuyService impl = mock(IGroupBuyService.class);
        when(impl.tryReserveGroupSeat(any())).thenAnswer(call -> {
            var request = call.<TryReserveGroupSeatRequestDTO>getArgument(0);
            if (request.getOrderId() == 91L) {
                throw new AppException("1002", "team full", ErrorCategory.CONFLICT);
            }
            return TryReserveGroupSeatResponseDTO.builder().orderId(request.getOrderId())
                    .status(reply(label, request.getOrderId())).build();
        });
        return service(IGroupBuyService.class, version, impl);
    }

    private static String reserve(OrderEntry order, String userId) {
        return reserve(order, userId, 90);
    }

    private static CompletableFuture<GroupBuyProvider.GroupTryResult> tryGroupSeat(GroupBuyProvider provider, long orderId) {
        return provider.tryReserveGroupSeatAsync(orderId, null, null, null, null, null, null, null);
    }

    private static String reserve(OrderEntry order, String userId, long orderId) {
        if (userId != null) {
            RpcContext.getClientAttachment().setAttachment(USER_ID, userId);
        }
        try {
            return order.reserve(orderId);
        } finally {
            RpcContext.removeClientAttachment();
        }
    }

    private static String reply(String release, long orderId) {
        return release + "/" + orderId + "/" + RpcContext.getServerAttachment().getAttachment(USER_ID);
    }

    private static <T> ServiceConfig<T> service(Class<T> type, String version, T implementation) {
        var service = new ServiceConfig<T>();
        service.setInterface(type);
        service.setRef(implementation);
        service.setVersion(version);
        service.setScope("remote");
        return service;
    }

    private static <T> T reference(DubboBootstrap bootstrap, Class<T> type, String version, int port) {
        var reference = new ReferenceConfig<T>();
        reference.setInterface(type);
        reference.setVersion(version);
        reference.setUrl("dubbo://127.0.0.1:" + port);
        reference.setInjvm(false);
        reference.setRetries(0);
        reference.setTimeout(5000);
        bootstrap.reference(reference);
        return reference.get();
    }
}
