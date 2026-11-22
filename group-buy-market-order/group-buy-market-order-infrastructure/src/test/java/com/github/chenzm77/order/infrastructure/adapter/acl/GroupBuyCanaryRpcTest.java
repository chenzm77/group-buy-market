package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.github.chenzm77.groupbuy.api.v1_0_0.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.v1_0_0.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.groupbuy.api.v1_0_0.dto.TryReserveGroupSeatResponseDTO;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.rpc.traffic.RpcTrafficAutoConfiguration;
import com.github.chenzm77.rpc.traffic.RpcTrafficRouter;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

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

    @Test
    void orderCallsTwoTypedGroupBuyReleasesOverTcpAndCanRollBackLive() throws Exception {
        var bootstrap = DubboBootstrap.newInstance(new FrameworkModel());
        IGroupBuyService stable = mock(IGroupBuyService.class);
        when(stable.tryReserveGroupSeat(any())).thenAnswer(call -> {
            var request = call.<TryReserveGroupSeatRequestDTO>getArgument(0);
            return TryReserveGroupSeatResponseDTO.builder().orderId(request.getOrderId())
                    .status(reply("old", request.getOrderId())).build();
        });
        var stableService = service(IGroupBuyService.class, IGroupBuyService.VERSION, stable);
        var candidateType = com.github.chenzm77.groupbuy.api.v1_0_1.IGroupBuyService.class;
        String candidateVersion = com.github.chenzm77.groupbuy.api.v1_0_1.IGroupBuyService.VERSION;
        var candidateService = service(candidateType, candidateVersion, orderId -> reply("new", orderId));

        ConfigService nacos = mock(ConfigService.class);
        NacosConfigManager manager = mock(NacosConfigManager.class);
        when(manager.getConfigService()).thenReturn(nacos);
        when(nacos.getConfigAndSignListener(anyString(), anyString(), anyLong(), any())).thenReturn(EMPTY);
        try {
            var protocol = new ProtocolConfig("dubbo", -1);
            protocol.setHost("127.0.0.1");
            protocol.setSerialization("hessian2");
            bootstrap.application(new ApplicationConfig("order-canary-test")).registry(new RegistryConfig("N/A"))
                    .protocol(protocol).service(stableService).service(candidateService).start();
            int port = stableService.getExportedUrls().getFirst().getPort();
            var stableAdapter = new GroupBuyProviderImpl();
            ReflectionTestUtils.setField(stableAdapter, "groupBuyService",
                    reference(bootstrap, IGroupBuyService.class, IGroupBuyService.VERSION, port));
            var candidateReference = reference(bootstrap, candidateType, candidateVersion, port);
            GroupBuyProvider candidateAdapter = (orderId, userId, spuId, activityId, action, team, count, expiry) ->
                    GroupBuyProvider.GroupTryResult.builder().status(candidateReference.tryReserveGroupSeat(orderId)).build();

            new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(RpcTrafficAutoConfiguration.class))
                    .withPropertyValues("spring.application.name=group-buy-market-order")
                    .withBean(NacosConfigManager.class, () -> manager)
                    .run(context -> {
                        var router = context.getBean(RpcTrafficRouter.class);
                        RpcTrafficRouter.Target<GroupBuyProvider> target = router.bind(SERVICE, IGroupBuyService.VERSION,
                                Map.of(IGroupBuyService.VERSION, stableAdapter, candidateVersion, candidateAdapter));
                        var orderService = service(OrderEntry.class, "1.0.0", orderId ->
                                target.current().tryReserveGroupSeat(orderId, null, null, null, null, null, null, null).getStatus());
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
                        assertEquals("old/90/43", reserve(order, "43"));
                        assertEquals("old/90/null", reserve(order, null));
                        listener.getValue().receiveConfigInfo(EMPTY);
                        assertEquals("old/90/42", reserve(order, "42"));
                    });
        } finally {
            RpcContext.removeClientAttachment();
            bootstrap.stop();
        }
    }

    @Test
    void springInjectsVersionSelectingPortAndValidatesItsBindingsOnStartup() throws Exception {
        ConfigService nacos = mock(ConfigService.class);
        var manager = mock(NacosConfigManager.class);
        when(manager.getConfigService()).thenReturn(nacos);
        var stable = mock(GroupBuyProviderImpl.class);
        var runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RpcTrafficAutoConfiguration.class))
                .withUserConfiguration(RpcClientConfiguration.class)
                .withPropertyValues("spring.application.name=group-buy-market-order")
                .withBean(NacosConfigManager.class, () -> manager)
                .withBean(GroupBuyProviderImpl.class, () -> stable)
                .withBean(GoodsProviderImpl.class, () -> mock(GoodsProviderImpl.class))
                .withBean(InventoryProviderImpl.class, () -> mock(InventoryProviderImpl.class))
                .withBean(MarketingProviderImpl.class, () -> mock(MarketingProviderImpl.class));
        when(nacos.getConfigAndSignListener(anyString(), anyString(), anyLong(), any())).thenReturn(EMPTY);
        runner.run(context -> {
            GroupBuyProvider port = context.getBean(GroupBuyProvider.class);
            assertNotSame(stable, port);
            port.tryReserveGroupSeat(9L, 42L, 3L, 4L, "JOIN", 5L, 2, 60L);
            verify(stable).tryReserveGroupSeat(9L, 42L, 3L, 4L, "JOIN", 5L, 2, 60L);
        });
        when(nacos.getConfigAndSignListener(anyString(), anyString(), anyLong(), any())).thenReturn("""
                {"schemaVersion":1,"services":{"group-buy-market-groupbuy":{"defaultVersion":"1.0.1"}}}
                """);
        runner.run(context -> org.assertj.core.api.Assertions.assertThat(context.getStartupFailure())
                .hasRootCauseMessage(SERVICE + " 缺少 1.0.1 的 RPC 适配器，已有 [1.0.0]"));
    }

    private static String reserve(OrderEntry order, String userId) {
        if (userId != null) {
            RpcContext.getClientAttachment().setAttachment(USER_ID, userId);
        }
        try {
            return order.reserve(90);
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
