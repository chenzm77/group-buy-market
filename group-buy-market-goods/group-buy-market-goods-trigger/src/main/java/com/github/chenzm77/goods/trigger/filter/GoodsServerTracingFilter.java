package com.github.chenzm77.goods.trigger.filter;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;

/**
 * Goods RPC 的 Server Span，覆盖同步处理及 AsyncContext 的最终响应。
 *
 * Agent 2.32.0 的 Dubbo 服务端埋点会在 invoke 返回时结束 Span，早于异步响应完成。
 * 本 Filter 由 GoodsServiceRpc 显式启用，并在该服务排除 Agent 的 opentelemetryserver，
 * 避免两个 Server Span。客户端埋点、SDK、采样和导出仍使用 Agent。
 */
public class GoodsServerTracingFilter implements Filter {

    private static final TextMapGetter<Invocation> ATTACHMENTS = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(Invocation invocation) {
            return invocation.getObjectAttachments().keySet();
        }

        @Override
        public String get(Invocation invocation, String key) {
            return invocation == null ? null : invocation.getAttachment(key);
        }
    };

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        Context parent = GlobalOpenTelemetry.getPropagators().getTextMapPropagator()
                .extract(Context.root(), invocation, ATTACHMENTS);
        String service = invoker.getInterface().getName();
        Span span = GlobalOpenTelemetry.getTracer("group-buy-market-goods.dubbo-server")
                .spanBuilder(service + "/" + invocation.getMethodName())
                .setSpanKind(SpanKind.SERVER)
                .setParent(parent)
                .setAttribute("rpc.system", "apache_dubbo")
                .setAttribute("rpc.service", service)
                .setAttribute("rpc.method", invocation.getMethodName())
                .startSpan();
        Context serverContext = parent.with(span);
        try (Scope scope = serverContext.makeCurrent()) {
            Result result = invoker.invoke(invocation);
            // Result 是 Dubbo 内部响应，不改变对外 DTO 契约；回调等待真正的异步响应。
            return result.whenCompleteWithContext(serverContext.wrapConsumer((response, error) ->
                    finish(span, error == null ? response.getException() : error)));
        } catch (RuntimeException | Error error) {
            finish(span, error);
            throw error;
        }
    }

    private void finish(Span span, Throwable error) {
        try {
            if (error != null) {
                span.recordException(error);
                span.setStatus(StatusCode.ERROR);
            }
        } finally {
            span.end();
        }
    }
}
