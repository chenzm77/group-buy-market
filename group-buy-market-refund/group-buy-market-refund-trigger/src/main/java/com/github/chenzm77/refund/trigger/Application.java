package com.github.chenzm77.refund.trigger;

import com.github.chenzm77.refund.api.v1_0_0.IRefundService;
import com.github.chenzm77.gateway.GatewayApiConfiguration;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

@SpringBootApplication(scanBasePackages = "com.github.chenzm77.refund")
@Import(GatewayApiConfiguration.class)
@EnableDubbo(scanBasePackages = "com.github.chenzm77.refund.trigger.rpc")
@EnableScheduling
@MapperScan("com.github.chenzm77.refund.infrastructure.dao.mapper")
public class Application {

    /** 本次发布的服务版本；RPC 导出与完整路由契约共同使用。 */
    public static final String SERVICE_VERSION = IRefundService.VERSION;
    public static void main(String[] args) {
        // 全项目使用 Dubbo 3；关闭旧版泛化异常兼容包装，保留公共 AppException 字段。
        System.setProperty("dubbo.compact.enable", "false");
        SpringApplication.run(Application.class, args);
    }
}
