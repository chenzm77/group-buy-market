# Group Buy Market Gateway

拼团电商系统的 Go 网关项目。当前只实现基于标准库 `net/http` 的网络接入，尚未接入路由、鉴权、业务限流或 Dubbo 调用。

## 目录结构

```text
group-buy-market-gateway/
├── go.mod                 # 模块标识、Go 版本要求和依赖声明
├── cmd/gateway/main.go    # 程序启动入口
├── internal/server/      # HTTP 接入、关闭流程和测试
├── .gitignore
└── README.md
```

## 运行与构建

使用 Go 1.26.5 或更新版本，在本目录执行：

```powershell
go run ./cmd/gateway
go build -o gateway.exe ./cmd/gateway
go test ./...
```

启动后监听 `:8080`。`main` 创建 TCP 监听器，`http.Server` 负责 accept、连接 goroutine 和 HTTP 协议处理；无需手动再写一套连接分发逻辑。

当前任意路径均只返回 HTTP `501 Not Implemented`，响应体为空，表示后续处理尚未实现。可在另一个终端验证：

```powershell
curl.exe -i http://127.0.0.1:8080/api/not-implemented
```

按 `Ctrl+C` 关闭：先停止接受新连接，再等待当前请求结束，最多等待 5 秒；超时后关闭剩余连接。请求头读取期限为 5 秒，空闲连接期限为 60 秒。

本项目是独立 Go 模块，使用 Go 工具链构建。后续引入第三方依赖时，由 Go 工具自动生成 `go.sum`。
