package com.github.chenzm77.order.trigger.gateway;

import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.order.infrastructure.gateway.GatewayApiScanner;
import com.github.chenzm77.order.infrastructure.gateway.NacosGatewayApiPublisher;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.spring.ServiceBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Order 首个接入样例：启动完成后只发布一次完整契约，不修改下单编排。 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "gateway-api", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OrderGatewayApiRegistration implements ApplicationListener<ApplicationReadyEvent> {
    public static final String SERVICE_NAME = "group-buy-market-order";
    // 接口目录变更时随制品递增；不从动态 Nacos 配置读取。回滚也使用新的批次。
    public static final long RELEASE_REVISION = 1;

    private final ApplicationContext context;
    private final GatewayApiScanner scanner;
    private final NacosGatewayApiPublisher publisher;
    private final AtomicBoolean registrationStarted = new AtomicBoolean();

    public OrderGatewayApiRegistration(ApplicationContext context, GatewayApiScanner scanner,
                                        @Lazy NacosGatewayApiPublisher publisher) {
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
            GatewayApiManifest manifest = scanner.scan(services, SERVICE_NAME, RELEASE_REVISION);
            NacosGatewayApiPublisher.PublicationResult result = publisher.publish(manifest);
            if (result == NacosGatewayApiPublisher.PublicationResult.SKIPPED_NEWER_REVISION) {
                log.warn("gateway API catalog skipped: dataId={}, localRevision={}, Nacos 已有更新批次，未覆盖",
                        manifest.dataId(), manifest.getReleaseRevision());
                return;
            }
            log.info("gateway API catalog ready: dataId={}, revision={}, routes={}, result={}",
                    manifest.dataId(), manifest.getReleaseRevision(), manifest.getRoutes().size(), result);
        } catch (Exception error) {
            // 目录注册失败不等于订单服务不可用；保留 Nacos 原清单，不发布部分扫描结果。
            log.error("gateway API catalog registration failed: service={}, revision={}, "
                    + "业务服务继续启动；请修复后重启以重新注册，网关清单可能未更新",
                    SERVICE_NAME, RELEASE_REVISION, error);
        }
    }
}
