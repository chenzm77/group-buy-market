// Package httpapi 提供统一入口；协议处理器负责调用和响应传输。
package httpapi

import (
	"log/slog"
	"net/http"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/trace"
)

// RouteMatcher 由 route.Router 实现；固定本次入口策略及候选契约。
type RouteMatcher interface {
	Match(method, path string) (route.VersionSelector, bool)
}

// gatewayRoutingHandler 是第二层 HTTP 处理器，负责匹配、选版和鉴权，再交给路由的执行计划。
type gatewayRoutingHandler struct {
	router        RouteMatcher
	authenticator auth.Provider
}

func NewGatewayRoutingHandler(router RouteMatcher, authenticator auth.Provider) *gatewayRoutingHandler {
	if authenticator == nil {
		authenticator = auth.New(nil)
	}
	return &gatewayRoutingHandler{router: router, authenticator: authenticator}
}

func (handler *gatewayRoutingHandler) ServeHTTP(w http.ResponseWriter, request *http.Request) {
	started := time.Now()
	writer := &responseWriter{ResponseWriter: w}
	path := "unmatched"
	serviceName, serviceVersion := "", ""
	defer func() {
		status := writer.status
		if status == 0 {
			if writer.aborted || request.Context().Err() != nil {
				status = 499
			} else {
				status = 500
			}
		}
		level := slog.LevelInfo
		if status >= 500 {
			level = slog.LevelWarn
		} else if status >= 400 {
			level = slog.LevelDebug
		}
		slog.Log(request.Context(), level, "网关请求处理完成", "event", "gateway.request.completed", "httpMethod", request.Method, "path", path, "status", status, "targetService", serviceName, "targetVersion", serviceVersion, "durationMs", float64(time.Since(started).Microseconds())/1000, "responseBytes", writer.size)
	}()
	var versionSelector route.VersionSelector
	var found bool
	if matcher, ok := handler.router.(interface {
		MatchRequest(*http.Request) (route.VersionSelector, bool)
	}); ok {
		versionSelector, found = matcher.MatchRequest(request)
	} else {
		versionSelector, found = handler.router.Match(request.Method, request.URL.Path)
	}
	if !found {
		writeResponse(writer, response{status: 404})
		return
	}
	authentication := &requestAuth{request: request, authenticator: handler.authenticator}
	var userID int64
	var selectionFailure *requestFailure
	path, canary, vary := route.EntryInfo(versionSelector, request)
	if canary {
		writer.Header().Set("Cache-Control", "private, no-store")
		if versionSelector.NeedsIdentity() {
			vary = handler.authenticator.VaryHeader()
		}
		if vary != "" {
			writer.Header().Add("Vary", vary)
		}
	}
	if versionSelector.NeedsIdentity() {
		identity, failure := authentication.identify()
		selectionFailure = failure
		if identity != nil {
			userID = identity.UserID
		}
	}
	resolvedRoute, found := route.DispatchRequest(versionSelector, userID, request)
	serviceName, serviceVersion = resolvedRoute.ServiceName, resolvedRoute.ServiceVersion
	if !found && selectionFailure == nil {
		writeResponse(writer, response{status: 404})
		return
	}
	if selectionFailure != nil {
		serviceName, serviceVersion = "", ""
	}
	span := trace.SpanFromContext(request.Context())
	span.SetName(request.Method + " " + path)
	span.SetAttributes(attribute.String("http.route", path), attribute.String("gateway.target.service", serviceName), attribute.String("gateway.target.version", serviceVersion))
	if labeler, ok := otelhttp.LabelerFromContext(request.Context()); ok {
		labeler.Add(attribute.String("http.route", path))
	}
	if !found {
		if selectionFailure != nil {
			writeResponse(writer, jsonErrorAdapter(selectionFailure))
		}
		return
	}
	plan, ok := resolvedRoute.ExecutionPlan.(*executionPlan)
	if !ok || plan == nil {
		slog.ErrorContext(request.Context(), "路由缺少有效的执行计划", "path", path)
		writeResponse(writer, jsonErrorAdapter(fail(503, "ROUTE_UNAVAILABLE", "接口配置不可用")))
		return
	}
	if selectionFailure != nil {
		plan.reject(writer, request, selectionFailure)
		return
	}
	identity, failure := authentication.authorize(resolvedRoute.Access)
	if failure != nil {
		plan.reject(writer, request, failure)
		return
	}
	// 可信身份在调用前确定；所有后续阶段复用，不再读取认证凭证。
	plan.serveAuthorized(writer, request, identity, handler.authenticator)
}
