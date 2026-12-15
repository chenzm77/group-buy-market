package com.github.chenzm77.gateway;

import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.apache.dubbo.rpc.service.GenericService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 Dubbo TCP + 泛化调用；直连隔离验证接口 version，不冒充 Nacos 服务发现联调。 */
class DubboVersionIsolationTest {
    @Test
    void genericCallsUseTheVersionFromEachIndependentManifest() {
        FrameworkModel framework = new FrameworkModel();
        DubboBootstrap bootstrap = DubboBootstrap.newInstance(framework);
        ServiceConfig<VersionProbe> oldService = service("1.0.0");
        ServiceConfig<VersionProbe> newService = service("1.1.0");
        ReferenceConfig<GenericService> oldReference = null;
        ReferenceConfig<GenericService> newReference = null;
        ReferenceConfig<GenericService> missingReference = null;
        try {
            ProtocolConfig protocol = new ProtocolConfig("dubbo", -1);
            protocol.setHost("127.0.0.1");
            protocol.setSerialization("hessian2");
            bootstrap.application(new ApplicationConfig("gateway-version-probe"))
                    .registry(new RegistryConfig("N/A"))
                    .protocol(protocol).service(oldService).service(newService).start();
            GatewayApiScanner scanner = new GatewayApiScanner();
            var first = scanner.scan(List.of(oldService), "group-buy-market-user", "2.0.0");
            var second = scanner.scan(List.of(newService), "group-buy-market-user", "2.1.0");
            assertEquals("group-buy-market-user-gateway-api-2.0.0.json", first.dataId());
            assertEquals("group-buy-market-user-gateway-api-2.1.0.json", second.dataId());
            int port = oldService.getExportedUrls().getFirst().getPort();
            assertEquals(10_000, first.getRoutes().getFirst().getBackend().dubbo().timeoutMs());
            assertEquals(port, newService.getExportedUrls().getFirst().getPort());
            oldReference = reference(bootstrap, port, first.getRoutes().getFirst().getBackend().dubbo().dubboVersion());
            newReference = reference(bootstrap, port, second.getRoutes().getFirst().getBackend().dubbo().dubboVersion());
            assertEquals("1.0.0", invoke(oldReference));
            assertEquals("1.1.0", invoke(newReference));
            missingReference = reference(bootstrap, port, "9.0.0");
            ReferenceConfig<GenericService> unavailable = missingReference;
            assertThrows(RuntimeException.class, () -> invoke(unavailable));
            // 调用不存在的版本失败后，现有版本仍保持各自的实现。
            assertEquals("1.0.0", invoke(oldReference));
            assertEquals("1.1.0", invoke(newReference));
        } finally {
            if (missingReference != null) missingReference.destroy();
            if (newReference != null) newReference.destroy();
            if (oldReference != null) oldReference.destroy();
            bootstrap.destroy();
            framework.destroy();
        }
    }

    private ServiceConfig<VersionProbe> service(String version) {
        ServiceConfig<VersionProbe> service = new ServiceConfig<>();
        service.setInterface(VersionProbe.class);
        service.setRef(new VersionProbeImpl(version));
        service.setVersion(version);
        service.setGroup("release-test");
        service.setScope("remote");
        return service;
    }

    private ReferenceConfig<GenericService> reference(DubboBootstrap bootstrap, int port, String version) {
        ReferenceConfig<GenericService> reference = new ReferenceConfig<>();
        reference.setInterface(VersionProbe.class);
        reference.setGeneric("true");
        reference.setVersion(version);
        reference.setGroup("release-test");
        reference.setUrl("dubbo://127.0.0.1:" + port);
        reference.setInjvm(false);
        reference.setRetries(0);
        reference.setTimeout(3000);
        bootstrap.reference(reference);
        return reference;
    }

    private Object invoke(ReferenceConfig<GenericService> reference) {
        return reference.get().$invoke("version", new String[0], new Object[0]);
    }

    public interface VersionProbe {
        @GatewayApi(path = "/api/users/version", timeoutMs = 10_000, method = GatewayHttpMethod.GET, access = GatewayAccess.PUBLIC)
        String version();
    }

    public static class VersionProbeImpl implements VersionProbe {
        private final String version;
        public VersionProbeImpl(String version) { this.version = version; }
        public String version() { return version; }
    }
}
