package com.github.chenzm77.order.trigger.observability;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.LongUpDownCounter;
import io.opentelemetry.api.metrics.Meter;
import org.springframework.stereotype.Component;

import java.util.List;

/** 创建订单 RPC 的三个技术指标；只记录调用，不判断订单是否成功创建。 */
@Component
public class OrderCreationMetrics {

    private final LongCounter requests;
    private final DoubleHistogram duration;
    private final LongUpDownCounter inFlight;

    public OrderCreationMetrics() {
        // 复用 Agent 管理的 SDK 和导出器；未挂载 Agent 时默认是 no-op，不影响下单。
        this(GlobalOpenTelemetry.getMeter("com.github.chenzm77.order.creation"));
    }

    OrderCreationMetrics(Meter meter) {
        requests = meter.counterBuilder("order.creation.requests")
                .setDescription("创建订单 RPC 调用次数，包含重试、身份校验失败、限流和业务异常")
                .build();
        duration = meter.histogramBuilder("order.creation.duration")
                .setDescription("创建订单 RPC 从进入到退出的耗时，不包含后续异步 Confirm")
                .setUnit("s")
                // 秒级边界覆盖毫秒到十秒；用于查询平均耗时和估算 P95，不逐次保存请求。
                .setExplicitBucketBoundariesAdvice(List.of(
                        0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0))
                .build();
        inFlight = meter.upDownCounterBuilder("order.creation.in_flight")
                .setDescription("本实例当前尚未退出的创建订单 RPC 数，不是数据库中 TRYING 流程的数量")
                .build();
    }

    public void requestStarted() {
        requests.add(1);
        inFlight.add(1);
    }

    public void requestFinished(double elapsedSeconds) {
        inFlight.add(-1);
        duration.record(elapsedSeconds);
    }
}
