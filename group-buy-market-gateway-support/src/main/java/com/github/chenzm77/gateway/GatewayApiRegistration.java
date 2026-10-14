package com.github.chenzm77.gateway;

import com.github.chenzm77.common.gateway.GatewayApiManifest;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.spring.ServiceBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** 启动完成后扫描并发布本服务完整清单；注册失败只记录日志，不终止业务服务。 */
@Slf4j
public class GatewayApiRegistration implements ApplicationListener<ApplicationReadyEvent> {
    private final String serviceName;
    private final long releaseRevision;

    private final ApplicationContext context;
    private final GatewayApiScanner scanner;
    private final NacosGatewayApiPublisher publisher;
    private final AtomicBoolean registrationStarted = new AtomicBoolean();

    public GatewayApiRegistration(ApplicationContext context, GatewayApiScanner scanner,
                                  NacosGatewayApiPublisher publisher, String serviceName, long releaseRevision) {
        this.serviceName = serviceName;
        this.releaseRevision = releaseRevision;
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
            GatewayApiManifest manifest = scanner.scan(services, serviceName, releaseRevision);
            NacosGatewayApiPublisher.PublicationResult result = publisher.publish(manifest);
            if (result == NacosGatewayApiPublisher.PublicationResult.SKIPPED_NEWER_REVISION) {
                log.warn("gateway API catalog skipped: dataId={}, localRevision={}, Nacos 已有更新批次，未覆盖",
                        manifest.dataId(), manifest.getReleaseRevision());
                return;
            }
            log.info("gateway API catalog ready: dataId={}, revision={}, routes={}, result={}",
                    manifest.dataId(), manifest.getReleaseRevision(), manifest.getRoutes().size(), result);
        } catch (Exception error) {
            // 目录注册失败不等于业务服务不可用；保留 Nacos 原清单，不发布部分扫描结果。
            log.error("gateway API catalog registration failed: service={}, revision={}, "
                    + "业务服务继续启动；请修复后重启以重新注册，网关清单可能未更新",
                    serviceName, releaseRevision, error);
        }
    }
}
