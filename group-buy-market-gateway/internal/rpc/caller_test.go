package rpc

import (
	"context"
	"reflect"
	"testing"
	"time"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"dubbo.apache.org/dubbo-go/v3/filter/generic"
	hessian "github.com/apache/dubbo-go-hessian2"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
)

// 通过真正的 Client.Invoke 验证身份适配，不让 HTTP 测试依赖 SDK attachment 的结构。
func TestCallerBecomesFreshTrustedAttachmentsAtRPCBoundary(t *testing.T) {
	for _, test := range []struct {
		name   string
		caller auth.Caller
		want   map[string]any
	}{
		{"anonymous", auth.Caller{}, map[string]any{}},
		{"authenticated", auth.Caller{UserID: 9007199254740993, Role: "USER", Phone: "13800000000", SessionID: "sid"}, map[string]any{
			"x-gbm-user-id": "9007199254740993", "x-gbm-role": "USER", "x-gbm-phone": "13800000000", "x-gbm-session-id": "sid",
		}},
		{"logout-credentials-not-identity", auth.Caller{SessionID: "expired", RefreshToken: "rt"}, map[string]any{
			"x-gbm-session-id": "expired", "x-gbm-refresh-token": "rt",
		}},
	} {
		for _, original := range []any{
			map[string]any{"traceparent": "trace", "x-gbm-user-id": "forged", "X-GBM-ROLE": "ADMIN", "x-gbm-refresh-token": "forged"},
			map[string]string{"traceparent": "trace", "x-gbm-user-id": "forged", "X-GBM-ROLE": "ADMIN", "x-gbm-refresh-token": "forged"},
		} {
			t.Run(test.name, func(t *testing.T) {
				called := false
				c := newClient(time.Second, func(referenceKey) (*generic.GenericService, error) {
					return &generic.GenericService{Invoke: func(ctx context.Context, _ string, _ []string, _ []hessian.Object) (any, error) {
						called = true
						fields := ctx.Value(constant.AttachmentKey).(map[string]any)
						if fields["traceparent"] != "trace" || fields[constant.TimeoutKey] == nil {
							t.Fatal("lost propagation or request deadline")
						}
						delete(fields, "traceparent")
						delete(fields, constant.TimeoutKey)
						if !reflect.DeepEqual(fields, test.want) {
							t.Fatalf("unexpected SDK attachments: %v", fields)
						}
						fields["sdk-mutation"] = true
						return nil, nil
					}}, nil
				})
				parent := context.WithValue(context.Background(), constant.AttachmentKey, original)
				ctx := auth.WithCaller(parent, test.caller)
				if _, err := c.Invoke(ctx, testResolvedRoute(), []any{map[string]any{}}); err != nil || !called {
					t.Fatalf("called=%v err=%v", called, err)
				}
				if auth.CallerFromContext(ctx) != test.caller || reflect.ValueOf(original).Len() != 4 {
					t.Fatal("RPC mutated caller or parent attachments")
				}
				if reflect.ValueOf(original).MapIndex(reflect.ValueOf("x-gbm-user-id")).Interface() != "forged" {
					t.Fatal("RPC replaced parent's identity")
				}
			})
		}
	}
}
