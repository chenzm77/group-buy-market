package com.github.chenzm77.gateway;

import com.github.chenzm77.common.gateway.GatewayApiManifest;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.spring.ServiceBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;

import java.util.List;
import java.util.ArrayList;
import com.github.chenzm77.common.gateway.GatewayRoute;
import java.util.concurrent.atomic.AtomicBoolean;

/** 启动完成后扫描并发布本服务完整清单；注册失败只记录日志，不终止业务服务。 */
@Slf4j
public class GatewayApiRegistration implements ApplicationListener<ApplicationReadyEvent> {
    private final String serviceName;
    private final String serviceVersion;

    private final ApplicationContext context;
    private final GatewayApiScanner scanner;
    private final NacosGatewayApiPublisher publisher;
    private final AtomicBoolean registrationStarted = new AtomicBoolean();

    public GatewayApiRegistration(ApplicationContext context, GatewayApiScanner scanner,
                                  NacosGatewayApiPublisher publisher, String serviceName, String serviceVersion) {
        this.serviceName = serviceName;
        this.serviceVersion = serviceVersion;
        this.context = context;
        this.scanner = scanner;
        this.publisher = publisher;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (event.getApplicationContext() != context || !registrationStarted.compareAndSet(false, true))
            return;
        try {
            List<ServiceConfig<?>> services = context.getBeansOfType(ServiceBean.class).values().stream()
                    .<ServiceConfig<?>>map(service -> service).toList();
            var contributors = context.getBeansOfType(GatewayRouteContributor.class).values();
            List<GatewayRoute> routes = new ArrayList<>();
            // 仅显式 HTTP 贡献者可跳过 Dubbo 扫描；完全未声明时仍由扫描器拒绝空发布。
            if (!services.isEmpty() || contributors.isEmpty())
                routes.addAll(scanner.scan(services, serviceName, serviceVersion).getRoutes());
            contributors.forEach(contributor -> routes.addAll(contributor.routes(serviceVersion)));
            GatewayApiManifest manifest = new GatewayApiManifest(GatewayApiManifest.SCHEMA_VERSION,
                    serviceName, serviceVersion, routes);
            NacosGatewayApiPublisher.PublicationResult result = publisher.publish(manifest);
            log.info("gateway API catalog ready: dataId={}, serviceVersion={}, routes={}, result={}",
                    manifest.dataId(), manifest.getServiceVersion(), manifest.getRoutes().size(), result);
        } catch (Exception error) {
            // 目录注册失败不等于业务服务不可用；保留 Nacos 原清单，不发布部分扫描结果。
            log.error("gateway API catalog registration failed: service={}, serviceVersion={}, "
                    + "业务服务继续启动；请修复后重启以重新注册，网关清单可能未更新",
                    serviceName, serviceVersion, error);
        }
    }
}
