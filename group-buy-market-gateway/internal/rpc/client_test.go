package rpc

import (
	"context"
	"errors"
	"reflect"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"dubbo.apache.org/dubbo-go/v3/filter/generic"
	"dubbo.apache.org/dubbo-go/v3/registry"
	hessian "github.com/apache/dubbo-go-hessian2"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func testResolvedRoute() route.ResolvedRoute {
	return route.ResolvedRoute{ServiceName: "goods", Route: route.Route{
		Backend: route.Backend{Type: "dubbo", Dubbo: &route.DubboBackend{InterfaceName: "example.GoodsService", MethodName: "detail", ParameterTypes: []string{"example.DetailRequest"}}}, Behavior: route.DefaultBehavior(),
	}}
}

func TestConcurrentRequestsShareOneReference(t *testing.T) {
	var created, invoked atomic.Int32
	started, release := make(chan struct{}), make(chan struct{})
	c := newClient(3*time.Second, func(referenceKey) (*generic.GenericService, error) {
		if created.Add(1) == 1 {
			close(started)
		}
		<-release
		return &generic.GenericService{Invoke: func(context.Context, string, []string, []hessian.Object) (any, error) {
			invoked.Add(1)
			return "ok", nil
		}}, nil
	})
	var workers sync.WaitGroup
	for range 32 {
		workers.Go(func() {
			value, err := c.Invoke(context.Background(), testResolvedRoute(), []any{map[string]any{"spuId": "42"}}, nil, "", "")
			if err != nil || value != "ok" {
				t.Errorf("Invoke = %v, %v", value, err)
			}
		})
	}
	<-started
	close(release)
	workers.Wait()
	if created.Load() != 1 || invoked.Load() != 32 {
		t.Fatalf("created=%d invoked=%d", created.Load(), invoked.Load())
	}
}

func TestReferenceIdentityAndFailedCreationRetry(t *testing.T) {
	var keys []referenceKey
	failure := errors.New("registry unavailable")
	c := newClient(time.Second, func(key referenceKey) (*generic.GenericService, error) {
		keys = append(keys, key)
		if len(keys) == 1 {
			return nil, failure
		}
		return &generic.GenericService{Invoke: func(context.Context, string, []string, []hessian.Object) (any, error) {
			return nil, nil
		}}, nil
	})
	resolvedRoute := testResolvedRoute()
	if _, err := c.Invoke(context.Background(), resolvedRoute, []any{nil}, nil, "", ""); !errors.Is(err, failure) {
		t.Fatalf("creation error = %v", err)
	}
	call := func() {
		t.Helper()
		if _, err := c.Invoke(context.Background(), resolvedRoute, []any{nil}, nil, "", ""); err != nil {
			t.Fatal(err)
		}
	}
	call() // 失败后重新创建。
	resolvedRoute.Route.Backend.Dubbo.MethodName = "anotherMethod"
	resolvedRoute.Route.Path = "/api/another"
	call() // 同一接口的另一方法不创建新引用。
	if len(keys) != 2 {
		t.Fatalf("same interface created %d references", len(keys))
	}
	resolvedRoute.Route.Backend.Dubbo.DubboGroup = "other"
	call()
	resolvedRoute.Route.Backend.Dubbo.DubboVersion = "2"
	call()
	resolvedRoute.ServiceName = "other-app"
	call()
	resolvedRoute.Route.Backend.Dubbo.InterfaceName = "example.OtherService"
	call()
	if len(keys) != 6 {
		t.Fatalf("distinct identities: %v", keys)
	}
}

func TestReferenceWaitCanBeCancelled(t *testing.T) {
	started, release := make(chan struct{}), make(chan struct{})
	c := newClient(time.Second, func(referenceKey) (*generic.GenericService, error) {
		close(started)
		<-release
		return &generic.GenericService{}, nil
	})
	done := make(chan struct{})
	go func() {
		defer close(done)
		_, _ = c.getReference(context.Background(), referenceKey{})
	}()
	defer func() { close(release); <-done }()
	<-started
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if _, err := c.getReference(ctx, referenceKey{}); !errors.Is(err, context.Canceled) {
		t.Fatalf("wait error = %v", err)
	}
}

func TestInvokePreservesArgumentsAndCopiesAttachments(t *testing.T) {
	resolvedRoute := testResolvedRoute()
	original := map[string]any{"trusted-user": "42"}
	arguments := []any{map[string]any{"spuId": "9007199254740993"}}
	failure := errors.New("provider error")
	c := newClient(time.Second, func(referenceKey) (*generic.GenericService, error) {
		return &generic.GenericService{Invoke: func(ctx context.Context, method string, types []string, args []hessian.Object) (any, error) {
			if method != resolvedRoute.Route.Backend.Dubbo.MethodName || !reflect.DeepEqual(types, resolvedRoute.Route.Backend.Dubbo.ParameterTypes) || !reflect.DeepEqual(args[0], arguments[0]) {
				t.Errorf("call = %s %v %v", method, types, args)
			}
			attachments := ctx.Value(constant.AttachmentKey).(map[string]any)
			if attachments["trusted-user"] != "42" {
				t.Error("attachment lost")
			}
			timeout, err := time.ParseDuration(attachments[constant.TimeoutKey].(string))
			if err != nil || timeout <= 0 || timeout > time.Second {
				t.Errorf("invalid timeout %v", attachments)
			}
			attachments["sdk-mutation"] = true
			return nil, failure
		}}, nil
	})
	ctx := context.WithValue(context.Background(), constant.AttachmentKey, original)
	if _, err := c.Invoke(ctx, resolvedRoute, arguments, nil, "", ""); !errors.Is(err, failure) {
		t.Fatalf("error = %v", err)
	}
	if len(original) != 1 {
		t.Fatalf("mutated caller attachments: %v", original)
	}
}

func TestInvalidOrCancelledCallDoesNotCreateReference(t *testing.T) {
	c := newClient(time.Second, func(referenceKey) (*generic.GenericService, error) {
		t.Fatal("unexpected reference creation")
		return nil, nil
	})
	if _, err := c.Invoke(context.Background(), testResolvedRoute(), nil, nil, "", ""); err == nil {
		t.Fatal("accepted wrong argument count")
	}
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	if _, err := c.Invoke(ctx, testResolvedRoute(), []any{nil}, nil, "", ""); !errors.Is(err, context.Canceled) {
		t.Fatal(err)
	}
}

func TestRegistrySettingsUseApplicationDiscovery(t *testing.T) {
	options := registry.NewOptions(registryOptions(config.Dubbo{RegistryGroup: "RPC_GROUP"}, config.Nacos{
		ServerAddr: "127.0.0.1:8848", Namespace: "dev", Group: "CONFIG_GROUP",
		Username: "user", Password: "secret", CacheDir: "cache", LogDir: "logs",
	})...)
	r := options.Registry
	if r.Protocol != "nacos" || r.RegistryType != constant.RegistryTypeService || r.Group != "RPC_GROUP" || r.Namespace != "dev" {
		t.Fatal("registry discovery identity does not match application registration")
	}
	if r.Address != "127.0.0.1:8848" || r.Username != "user" || r.Password != "secret" {
		t.Fatal("registry connection settings lost")
	}
	if r.UseAsConfigCenter != "false" {
		t.Fatal("must not reload application configuration through Dubbo")
	}
}

func TestRouteTimeoutAndParentBudget(t *testing.T) {
	var remaining time.Duration
	c := newClient(time.Second, func(referenceKey) (*generic.GenericService, error) {
		return &generic.GenericService{Invoke: func(ctx context.Context, _ string, _ []string, _ []hessian.Object) (any, error) {
			remaining, _ = time.ParseDuration(ctx.Value(constant.AttachmentKey).(map[string]any)[constant.TimeoutKey].(string))
			return nil, nil
		}}, nil
	})
	resolved := testResolvedRoute()
	resolved.Route.Backend.Dubbo.TimeoutMS = 10000
	for _, limit := range []time.Duration{12 * time.Second, 2 * time.Second} {
		ctx, cancel := context.WithTimeout(context.Background(), limit)
		_, err := c.Invoke(ctx, resolved, []any{nil}, nil, "", "")
		cancel()
		expected := min(10*time.Second, limit)
		if err != nil || remaining > expected || remaining < expected-time.Second {
			t.Fatalf("%s: %v", remaining, err)
		}
	}
}

func TestRetirementWaitsForInFlightCallAndReactivation(t *testing.T) {
	destroyed := 0
	client := &Client{references: make(map[referenceKey]*referenceState), create: func(_ referenceKey, ref *referenceState) {
		ref.destroy = func() { destroyed++ }
	}}
	key := referenceKey{"demo", "example.Service", "", "1.0.0"}
	active := []route.Manifest{{ServiceName: "demo", Routes: []route.Route{{Backend: route.Backend{
		Dubbo: &route.DubboBackend{InterfaceName: key.InterfaceName, DubboVersion: key.Version},
	}}}}}
	now := time.Now()
	ref, _ := client.getReference(context.Background(), key)
	client.Reconcile(nil, now)
	client.Reconcile(nil, now.Add(6*time.Minute))
	if destroyed != 0 {
		t.Fatal("retired in-flight reference")
	}
	client.release(ref)
	client.Reconcile(active, now.Add(7*time.Minute))
	client.Reconcile(nil, now.Add(8*time.Minute))
	if destroyed != 0 {
		t.Fatal("did not reset grace period")
	}
	client.Reconcile(nil, now.Add(14*time.Minute))
	if destroyed != 1 || len(client.references) != 0 {
		t.Fatal("retired reference retained")
	}
}
