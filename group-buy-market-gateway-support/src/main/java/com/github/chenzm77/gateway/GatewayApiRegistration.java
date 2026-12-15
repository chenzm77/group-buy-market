package com.github.chenzm77.gateway;

import com.alibaba.nacos.api.exception.NacosException;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.common.gateway.GatewayRoute;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.spring.ServiceBean;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 启动完成后扫描并发布本服务完整清单；暂时性失败后台退避重试，不阻塞后续业务。 */
@Slf4j
public class GatewayApiRegistration implements ApplicationListener<ApplicationReadyEvent>, DisposableBean {
    public enum Status { PENDING, RETRYING, PUBLISHED, REJECTED }
    private volatile Status status = Status.PENDING;
    private final ScheduledExecutorService retries = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("gateway-manifest-retry").factory());

    public Status status() {
        return status;
    }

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
            publish(manifest, 5);
        } catch (RuntimeException error) {
            reject(error);
        }
    }

    // 只重发完整的同一份清单，不在后台重新扫描已启动的 Spring 容器。
    void publish(GatewayApiManifest manifest, int delaySeconds) {
        try {
            var result = publisher.publish(manifest);
            status = Status.PUBLISHED;
            log.info("gateway API catalog ready: dataId={}, serviceVersion={}, routes={}, result={}",
                    manifest.dataId(), serviceVersion, manifest.getRoutes().size(), result);
        } catch (RuntimeException failure) {
            // 首次访问 @Lazy 的发布器时，Nacos 客户端初始化异常会被 Spring 包装。
            boolean temporary = failure instanceof NacosGatewayApiPublisher.RetryablePublicationException
                    || failure instanceof BeanCreationException creation && creation.contains(NacosException.class);
            if (!temporary) {
                reject(failure);
                return;
            }
            if (retries.isShutdown()) return;
            status = Status.RETRYING;
            log.warn("网关清单发布暂时失败，{} 秒后重试 dataId={}", delaySeconds, manifest.dataId(), failure);
            retries.schedule(() -> publish(manifest, Math.min(300, delaySeconds * 2)), delaySeconds, TimeUnit.SECONDS);
        }
    }

    private void reject(RuntimeException error) {
        status = Status.REJECTED;
        log.error("网关清单发布失败，需修复后重启 service={}, serviceVersion={}", serviceName, serviceVersion, error);
    }

    @Override
    public void destroy() {
        retries.shutdownNow();
    }
}
