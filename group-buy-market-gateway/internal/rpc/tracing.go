package rpc

import (
	"context"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/propagation"
	"go.opentelemetry.io/otel/trace"
)

// 泛化调用边界已由本包统一掌握，这里只做一处小型手动埋点。
// 不启用 Dubbo-go 3.3.2 自带的 OTel Filter：其 carrier 写入 []string，
// 这里明确使用字符串 attachment，对齐 Java Agent/Dubbo 的文本传播契约。
// 只记录接口/方法，不记录 DTO、用户凭证或远程异常原文。
func startRPCSpan(ctx context.Context, resolvedRoute route.ResolvedRoute, attachments map[string]any) (context.Context, trace.Span) {
	ctx, span := otel.Tracer("group-buy-market/gateway/rpc").Start(ctx,
		resolvedRoute.Route.Backend.Dubbo.InterfaceName+"/"+resolvedRoute.Route.Backend.Dubbo.MethodName,
		trace.WithSpanKind(trace.SpanKindClient), trace.WithAttributes(
			attribute.String("rpc.system", "apache_dubbo"),
			attribute.String("rpc.service", resolvedRoute.Route.Backend.Dubbo.InterfaceName),
			attribute.String("rpc.method", resolvedRoute.Route.Backend.Dubbo.MethodName),
		))
	carrier := propagation.MapCarrier{}
	otel.GetTextMapPropagator().Inject(ctx, carrier)
	// 删除可能残留的父调用传播字段，再注入当前 CLIENT Span，而不是直接传 SERVER Span。
	for _, key := range otel.GetTextMapPropagator().Fields() {
		delete(attachments, key)
	}
	for key, value := range carrier {
		attachments[key] = value
	}
	return ctx, span
}
