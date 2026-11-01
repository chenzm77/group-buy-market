package rpc

import (
	"context"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"reflect"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"dubbo.apache.org/dubbo-go/v3/client"
	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"dubbo.apache.org/dubbo-go/v3/common/extension"
	"dubbo.apache.org/dubbo-go/v3/filter/generic"
	"dubbo.apache.org/dubbo-go/v3/global"
	"dubbo.apache.org/dubbo-go/v3/graceful_shutdown"
	dubbohessian "dubbo.apache.org/dubbo-go/v3/protocol/dubbo/hessian2"
	hessian "github.com/apache/dubbo-go-hessian2"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/apperror"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/server"
)

type wireRoutes struct{ entry route.Entry }

type wireSessions struct{}

func (wireSessions) Find(_ context.Context, id string) (*auth.Session, error) {
	if id != "wire-session" {
		return nil, nil
	}
	return &auth.Session{SessionID: id, UserID: 9007199254740993, Role: "USER", Phone: "13800000000"}, nil
}

func (r wireRoutes) Lookup(method, path string) (route.Entry, bool) {
	return r.entry, method == r.entry.Route.HTTPMethod && path == r.entry.Route.Path
}

// 只在测试中实现一个很小的 Dubbo 对端：验证真实 SDK 发出的报文，而不是模拟 Invoke。
// 不启动 Nacos/Java，也不把这个对端当作真实跨语言联调的替代品。
func TestGenericInvocationOnDubboHessianWire(t *testing.T) {
	exceptionBodies := readExceptionFixtures(t)
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	var peers sync.WaitGroup
	accepted := make(chan struct{})
	received := make(chan []any, 2)
	peerErrors := make(chan error, 32)
	go func() {
		defer close(accepted)
		for {
			connection, err := listener.Accept()
			if err != nil {
				return
			}
			peers.Go(func() {
				defer connection.Close()
				_ = connection.SetDeadline(time.Now().Add(8 * time.Second))
				if err := serveDubboTestPeer(connection, received, exceptionBodies); err != nil {
					// 连接故障/关闭时可能同时产生很多 EOF，诊断队列满了也不能卡住清理。
					select {
					case peerErrors <- err:
					default:
					}
				}
			})
		}
	}()
	t.Cleanup(func() {
		// 这个包只有此测试创建真实 SDK 连接；其他测试使用引用工厂替身。
		extension.GetProtocol("dubbo").Destroy()
		listener.Close()
		<-accepted
		peers.Wait()
	})

	sdk, err := client.NewClient(
		client.SetClientApplication(&global.ApplicationConfig{Name: "gateway-wire-test"}),
		client.WithClientProtocolDubbo(), client.WithClientNoCheck(),
		client.WithClientClusterFailFast(), client.WithClientRetries(0),
		client.WithClientLoadBalanceRandom(), client.WithClientRequestTimeout(3*time.Second),
		client.WithClientShutdown(graceful_shutdown.WithoutInternalSignal()),
	)
	if err != nil {
		t.Fatal(err)
	}
	c := newClient(3*time.Second, func(key referenceKey) (*generic.GenericService, error) {
		return sdk.NewGenericService(key.InterfaceName,
			client.WithURL("dubbo://"+listener.Addr().String()),
			client.WithGroup(key.Group), client.WithVersion(key.Version))
	})
	entry := testEntry()
	entry.Route.DubboGroup, entry.Route.DubboVersion = "test-group", "1.0"
	ctx := context.WithValue(context.Background(), constant.AttachmentKey, map[string]any{"test-header": "from-context"})
	value, err := c.Invoke(ctx, entry, []any{map[string]any{"spuId": "9007199254740993"}})
	if err != nil {
		select {
		case peerErr := <-peerErrors:
			t.Logf("peer: %v", peerErr)
		default:
		}
		t.Fatal(err)
	}
	// SDK 可能返回指向通用值的指针，HTTP 层同样会解开它。
	decoded := reflect.ValueOf(value)
	for decoded.Kind() == reflect.Pointer || decoded.Kind() == reflect.Interface {
		decoded = decoded.Elem()
	}
	if decoded.Kind() != reflect.Map {
		t.Fatalf("result = %T %#v", value, value)
	}
	result := decoded.Interface().(map[any]any)
	if result["spuId"] != int64(9007199254740993) {
		t.Fatalf("result = %#v", result)
	}

	select {
	case fields := <-received:
		// Dubbo body：协议版本、接口、版本、$invoke、参数描述，再是泛化调用三个参数和 attachments。
		if fields[1] != entry.Route.InterfaceName || fields[2] != "1.0" || fields[3] != "$invoke" || fields[5] != entry.Route.MethodName {
			t.Fatalf("wrong invocation identity: %#v", fields)
		}
		if fields[4] != "Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/Object;" {
			t.Fatalf("signature = %v", fields[4])
		}
		types := reflect.ValueOf(fields[6])
		if types.Len() != 1 || types.Index(0).Interface() != "example.DetailRequest" {
			t.Fatalf("parameter types = %#v", fields[6])
		}
		args := reflect.ValueOf(fields[7])
		if args.Len() != 1 {
			t.Fatalf("args = %#v", fields[7])
		}
		dto := args.Index(0).Interface().(map[any]any)
		if dto["spuId"] != "9007199254740993" {
			t.Fatalf("DTO = %#v", dto)
		}
		attachments := fields[8].(map[any]any)
		if attachments["generic"] != "true" || attachments["group"] != "test-group" || attachments["test-header"] != "from-context" {
			t.Fatalf("attachments = %#v", attachments)
		}
		timeout, err := strconv.Atoi(fmt.Sprint(attachments[constant.TimeoutKey]))
		if err != nil || timeout < 1 || timeout > 3000 {
			t.Fatalf("wire timeout = %v", attachments[constant.TimeoutKey])
		}
	case <-time.After(time.Second):
		t.Fatal("no wire request captured")
	}

	// 走真实 HTTP Handler -> 本项目 RPC Client -> Dubbo-go -> Hessian2 报文。
	// 不只测 JSON 解码，还要确认嵌套容器和数字经过 SDK 后仍能正确传递。
	for _, method := range []string{"POST", "PUT", "PATCH", "DELETE"} {
		t.Run(method+"-nested-JSON", func(t *testing.T) {
			httpEntry := entry
			httpEntry.Route.Path, httpEntry.Route.HTTPMethod, httpEntry.Route.Access = "/api/test/save", method, route.Public
			httpEntry.Route.MethodName = "save"
			request := httptest.NewRequest(method, httpEntry.Route.Path, strings.NewReader(`{
				"spuId":9007199254740993,"amount":1234567890.12345678901234567890,
				"enabled":true,"remark":null,"empty":{},"ids":[1,9007199254740993],
				"items":[{"skuId":42,"labels":["拼团"]}]
			}`))
			request.Header.Set("Content-Type", "application/json")
			response := httptest.NewRecorder()
			server.NewHandler(wireRoutes{httpEntry}, c, nil, nil).ServeHTTP(response, request)
			if response.Code != 200 || response.Body.String() != `{"spuId":9007199254740993}` {
				t.Fatalf("HTTP response = %d %s", response.Code, response.Body.String())
			}
			select {
			case fields := <-received:
				if fields[5] != "save" {
					t.Fatalf("method = %v", fields[5])
				}
				args := reflect.ValueOf(fields[7])
				if args.Len() != 1 {
					t.Fatalf("args = %#v", fields[7])
				}
				dto := args.Index(0).Interface().(map[any]any)
				if dto["spuId"] != int64(9007199254740993) || dto["amount"] != "1234567890.12345678901234567890" ||
					dto["enabled"] != true || dto["remark"] != nil || len(dto["empty"].(map[any]any)) != 0 {
					t.Fatalf("DTO = %#v", dto)
				}
				ids := reflect.ValueOf(dto["ids"])
				if ids.Len() != 2 || ids.Index(0).Interface() != int64(1) || ids.Index(1).Interface() != int64(9007199254740993) {
					t.Fatalf("ids = %#v", dto["ids"])
				}
				items := reflect.ValueOf(dto["items"])
				item := items.Index(0).Interface().(map[any]any)
				labels := reflect.ValueOf(item["labels"])
				if item["skuId"] != int64(42) || labels.Len() != 1 || labels.Index(0).Interface() != "拼团" {
					t.Fatalf("nested DTO = %#v", item)
				}
			case <-time.After(time.Second):
				t.Fatal("no JSON wire request captured")
			}
		})
	}

	t.Run("POST-zero-arguments", func(t *testing.T) {
		httpEntry := entry
		httpEntry.Route.Path, httpEntry.Route.HTTPMethod, httpEntry.Route.Access = "/api/test/reset", "POST", route.Public
		httpEntry.Route.MethodName, httpEntry.Route.ParameterTypes = "reset", nil
		response := httptest.NewRecorder()
		server.NewHandler(wireRoutes{httpEntry}, c, nil, nil).ServeHTTP(response, httptest.NewRequest("POST", httpEntry.Route.Path, nil))
		if response.Code != 200 {
			t.Fatalf("zero-arg HTTP response = %d %s", response.Code, response.Body.String())
		}
		select {
		case fields := <-received:
			if fields[5] != "reset" || fields[6] == nil || fields[7] == nil ||
				reflect.ValueOf(fields[6]).Len() != 0 || reflect.ValueOf(fields[7]).Len() != 0 {
				t.Fatalf("zero-arg invocation = %#v", fields)
			}
		case <-time.After(time.Second):
			t.Fatal("no zero-arg wire request captured")
		}
	})

	t.Run("authenticated-identity-on-wire", func(t *testing.T) {
		httpEntry := entry
		httpEntry.Route.Path, httpEntry.Route.HTTPMethod, httpEntry.Route.Access = "/api/test/identity", "GET", route.Login
		request := httptest.NewRequest("GET", httpEntry.Route.Path, nil)
		request.AddCookie(&http.Cookie{Name: "sessionId", Value: "wire-session"})
		request.AddCookie(&http.Cookie{Name: "refreshToken", Value: "not-for-this-route"})
		request.Header.Set("x-gbm-user-id", "forged")
		request.Header.Set("x-gbm-role", "ADMIN")
		response := httptest.NewRecorder()
		server.NewHandler(wireRoutes{httpEntry}, c, auth.New(wireSessions{}), nil).ServeHTTP(response, request)
		if response.Code != 200 {
			t.Fatalf("HTTP response=%d %s", response.Code, response.Body.String())
		}
		select {
		case fields := <-received:
			attachments := fields[8].(map[any]any)
			if attachments["x-gbm-user-id"] != "9007199254740993" || attachments["x-gbm-role"] != "USER" ||
				attachments["x-gbm-session-id"] != "wire-session" || attachments["x-gbm-phone"] != "13800000000" ||
				attachments["x-gbm-refresh-token"] != nil {
				t.Fatalf("incorrect trusted wire identity: %#v", attachments)
			}
		case <-time.After(time.Second):
			t.Fatal("no authenticated wire request captured")
		}
	})

	// Java 实际生成的异常响应体经过真实 Dubbo-go 解码/代理后，再交给 HTTP 层。
	// 覆盖带/不带 response attachments 两种报文，不用 Go 自己编码来证明自己正确。
	for name, status := range map[string]int{
		// HTTP 分类的完整映射由 server/errors_test.go 覆盖；这里只选两个业务异常，
		// 验证 Java 枚举/字段解码以及带、不带 response attachments 两种报文。
		"NOT_FOUND": 404, "CONFLICT": 409, "GENERIC": 502,
	} {
		t.Run("java-exception-"+name, func(t *testing.T) {
			errorEntry := entry
			errorEntry.Route.Path, errorEntry.Route.Access = "/api/test/error", route.Public
			errorEntry.Route.HTTPMethod, errorEntry.Route.MethodName = "GET", "fail_"+name
			_, err := c.Invoke(context.Background(), errorEntry, []any{map[string]any{}})
			awaitWireRequest(t, received)
			if err == nil {
				t.Fatal("exception response returned success")
			}
			var appErr *apperror.AppException
			if name == "GENERIC" {
				var genericErr *dubbohessian.GenericException
				if !errors.As(err, &genericErr) || errors.As(err, &appErr) {
					t.Fatalf("expected generic exception, got %T %#v", err, err)
				}
			} else if !errors.As(err, &appErr) {
				t.Fatalf("expected AppException, got %T %#v", err, err)
			}
			if status != 502 {
				if !errors.As(err, &appErr) || appErr.Category == nil || appErr.Category.Name != name ||
					appErr.Code != "TEST_"+name || appErr.Info != "业务拒绝："+name {
					t.Fatalf("business fields lost: %T %#v", err, err)
				}
			}
			response := httptest.NewRecorder()
			server.NewHandler(wireRoutes{errorEntry}, c, nil, nil).ServeHTTP(response, httptest.NewRequest("GET", errorEntry.Route.Path, nil))
			awaitWireRequest(t, received)
			if response.Code != status || strings.Contains(response.Body.String(), "SECRET") {
				t.Fatalf("HTTP response = %d %s", response.Code, response.Body.String())
			}
			var body map[string]string
			if err := json.Unmarshal(response.Body.Bytes(), &body); err != nil {
				t.Fatal(err)
			}
			if len(body) != 2 {
				t.Fatalf("unexpected error envelope: %v", body)
			}
			if status != 502 && (body["code"] != "TEST_"+name || body["info"] != "业务拒绝："+name) {
				t.Fatalf("incorrect public error: %v", body)
			}
		})
	}
}

func awaitWireRequest(t *testing.T, received <-chan []any) {
	t.Helper()
	select {
	case <-received:
	case <-time.After(time.Second):
		t.Fatal("no exception test request captured")
	}
}

func readExceptionFixtures(t *testing.T) map[string][]byte {
	t.Helper()
	data, err := os.ReadFile("testdata/exceptions.txt")
	if err != nil {
		t.Fatal(err)
	}
	bodies := make(map[string][]byte)
	for _, line := range strings.Split(strings.TrimSpace(string(data)), "\n") {
		parts := strings.Fields(line)
		if len(parts) != 2 {
			t.Fatalf("invalid fixture line: %q", line)
		}
		body, err := base64.StdEncoding.DecodeString(parts[1])
		if err != nil {
			t.Fatal(err)
		}
		bodies["fail_"+parts[0]] = body
	}
	return bodies
}

func serveDubboTestPeer(conn net.Conn, received chan<- []any, exceptionBodies map[string][]byte) error {
	for {
		header := make([]byte, 16)
		if _, err := io.ReadFull(conn, header); err != nil {
			return err
		}
		if header[0] != 0xda || header[1] != 0xbb || header[2]&0x1f != 2 {
			return fmt.Errorf("expected Dubbo + Hessian2 header: %x", header)
		}
		size := binary.BigEndian.Uint32(header[12:])
		if size > 1024*1024 {
			return fmt.Errorf("test packet too large")
		}
		body := make([]byte, size)
		if _, err := io.ReadFull(conn, body); err != nil {
			return err
		}
		encoder := hessian.NewEncoder()
		var exceptionBody []byte
		if header[2]&0x20 != 0 {
			// 心跳同样要回应，不把它误认为业务调用。
			_ = encoder.Encode(nil)
			header[2] = 0x22
		} else {
			decoder := hessian.NewDecoder(body)
			fields := make([]any, 9)
			for index := range fields {
				field, err := decoder.Decode()
				if err != nil {
					return fmt.Errorf("decode field %d: %w", index, err)
				}
				fields[index] = field
			}
			received <- fields
			exceptionBody = exceptionBodies[fmt.Sprint(fields[5])]
			// RESPONSE_VALUE=1，保留请求 ID；返回 Java 泛化调用通常使用的 Map 形状。
			_ = encoder.Encode(int32(1))
			if err := encoder.Encode(map[string]any{"class": "example.Response", "spuId": int64(9007199254740993)}); err != nil {
				return err
			}
			header[2] = 2
		}
		header[3] = 20 // Dubbo OK；不是 HTTP 状态码。
		responseBody := encoder.Buffer()
		if exceptionBody != nil {
			responseBody = exceptionBody
		}
		binary.BigEndian.PutUint32(header[12:], uint32(len(responseBody)))
		if _, err := conn.Write(append(header, responseBody...)); err != nil {
			return err
		}
	}
}
