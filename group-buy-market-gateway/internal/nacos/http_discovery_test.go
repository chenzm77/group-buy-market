package nacos

import (
	"context"
	"errors"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"testing"
	"time"

	"github.com/nacos-group/nacos-sdk-go/v2/model"
	"github.com/nacos-group/nacos-sdk-go/v2/vo"
)

type namingSource struct {
	subscription                    *vo.SubscribeParam
	read                            vo.SelectAllInstancesParam
	subscribes, reads, unsubscribes int
	instances                       []model.Instance
}

func (s *namingSource) Subscribe(p *vo.SubscribeParam) error {
	s.subscribes++
	s.subscription = p
	return nil
}
func (s *namingSource) Unsubscribe(*vo.SubscribeParam) error { s.unsubscribes++; return nil }
func (s *namingSource) SelectAllInstances(p vo.SelectAllInstancesParam) ([]model.Instance, error) {
	s.read = p
	s.reads++
	return s.instances, nil
}
func TestHTTPDiscoveryUsesSubscriptionAndExactVersion(t *testing.T) {
	instance := func(version string, port uint64) model.Instance {
		return model.Instance{Ip: "127.0.0.1", Port: port, Weight: 1, Healthy: true, Enable: true, Metadata: map[string]string{"serviceVersion": version}}
	}
	a, b := instance("1.0.0", 8081), instance("2.0.0", 8082)
	disabled := instance("2.0.0", 8083)
	disabled.Enable = false
	source := &namingSource{instances: []model.Instance{a, b, disabled, instance("", 8084)}}
	closed := false
	d := newHTTPDiscovery(source, "TEST_HTTP", func() { closed = true })
	const service = "demo"
	if err := d.Prepare(service); err != nil {
		t.Fatal(err)
	}
	if err := d.Prepare(service); err != nil {
		t.Fatal(err)
	}
	for range 5 {
		addresses, err := d.Resolve(context.Background(), service, "2.0.0")
		if err != nil || len(addresses) != 1 || addresses[0] != "http://127.0.0.1:8082" {
			t.Fatal(addresses, err)
		}
	}
	if source.subscribes != 1 || source.reads != 1 {
		t.Fatal("requests performed discovery IO")
	}
	if source.subscription.ServiceName != service || source.subscription.GroupName != "TEST_HTTP" ||
		source.read.ServiceName != service || source.read.GroupName != "TEST_HTTP" {
		t.Fatal("subscribed or read outside configured registry group")
	}
	b.Metadata["serviceVersion"] = "changed" // 已发布快照不引用 SDK 的可变 Map。
	addresses, _ := d.Resolve(context.Background(), service, "2.0.0")
	if len(addresses) != 1 {
		t.Fatal("mutable snapshot")
	}
	replacement := instance("2.0.0", 8443)
	replacement.Metadata["scheme"] = "https"
	badScheme := instance("2.0.0", 9999)
	badScheme.Metadata["scheme"] = "other"
	source.subscription.SubscribeCallback([]model.Instance{replacement, badScheme}, nil)
	addresses, err := d.Resolve(context.Background(), service, "2.0.0")
	if err != nil || len(addresses) != 1 || addresses[0] != "https://127.0.0.1:8443" {
		t.Fatal("instance replacement not picked up", addresses, err)
	}
	source.subscription.SubscribeCallback([]model.Instance{a}, nil)
	addresses, _ = d.Resolve(context.Background(), service, "2.0.0")
	if len(addresses) != 0 {
		t.Fatal("version fallback")
	}
	source.subscription.SubscribeCallback(nil, errors.New("offline"))
	if _, err := d.Resolve(context.Background(), service, "1.0.0"); err == nil {
		t.Fatal("subscription failure hidden")
	}
	d.Close()
	if source.unsubscribes != 1 || !closed {
		t.Fatal("discovery leaked")
	}
}

func TestHTTPDiscoveryTracksEachServiceEvenWhenInitiallyEmpty(t *testing.T) {
	source := &namingSource{}
	discovery := newHTTPDiscovery(source, "HTTP_TEST", nil)
	defer discovery.Close()
	ctx := context.Background()
	const version = "1.0.0"
	if err := discovery.Prepare("orders"); err != nil {
		t.Fatal(err)
	}
	orders := source.subscription
	if err := discovery.Prepare("users"); err != nil {
		t.Fatal(err)
	}
	instance := model.Instance{Ip: "127.0.0.1", Port: 8080, Healthy: true, Enable: true, Weight: 1,
		Metadata: map[string]string{"serviceVersion": version}}
	orders.SubscribeCallback([]model.Instance{instance}, nil)
	for service, count := range map[string]int{"orders": 1, "users": 0} {
		addresses, err := discovery.Resolve(ctx, service, version)
		if err != nil || len(addresses) != count {
			t.Fatalf("%s: addresses=%v err=%v", service, addresses, err)
		}
	}
	orders.SubscribeCallback(nil, nil)
	if addresses, err := discovery.Resolve(ctx, "orders", version); err != nil || len(addresses) != 0 {
		t.Fatalf("last node went offline: addresses=%v err=%v", addresses, err)
	}
}

func TestHTTPSubscriptionRetirement(t *testing.T) {
	source := &namingSource{}
	d := newHTTPDiscovery(source, "dev", nil)
	defer d.Close()
	if err := d.Prepare("demo"); err != nil {
		t.Fatal(err)
	}
	now := time.Now()
	d.Reconcile(nil, now)
	d.Reconcile([]route.Manifest{{ServiceName: "demo", Routes: []route.Route{{Backend: route.Backend{HTTP: &route.HTTPBackend{}}}}}}, now.Add(time.Minute))
	d.Reconcile(nil, now.Add(6*time.Minute))
	if source.unsubscribes != 0 {
		t.Fatal("retired after reactivation")
	}
	d.Reconcile(nil, now.Add(12*time.Minute))
	if source.unsubscribes != 1 {
		t.Fatal("inactive subscription retained")
	}
}
