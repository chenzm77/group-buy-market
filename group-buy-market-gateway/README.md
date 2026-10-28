# Group Buy Market Gateway

拼团电商系统的 Go 网关项目。当前实现 `net/http` 接入、Nacos 普通配置加载、接口清单订阅和内存路由查找。**尚未实现鉴权、业务限流、参数绑定、Dubbo 调用或业务响应处理。**

## 目录结构

```text
group-buy-market-gateway/
├── go.mod / go.sum        # 依赖与校验信息
├── configs/bootstrap.yaml # 本地 Nacos 坐标和导入清单
├── cmd/gateway/main.go    # 组装组件、启动、退出
├── internal/config/      # YAML 合并、环境变量解析、配置结构体
├── internal/nacos/       # Nacos SDK 的薄封装：读取、监听、取消、关闭
├── internal/route/       # Catalog/Manifest/Route、路由表、订阅同步
├── internal/server/      # HTTP 接入、固定路由查找、关闭流程
├── .gitignore
└── README.md
```

## 配置从哪里来

本地 `configs/bootstrap.yaml` 只保存引导信息。默认使用：

- Nacos 地址 `127.0.0.1:8848`，Namespace ID `group-buy-market-dev`，Group `GROUP_BUY_MARKET`。
- `imports` 当前只加载 `group-buy-market-gateway.yaml`，HTTP 和 Redis 配置都在这一份文件中；后续需要扩展配置时仍可按顺序追加，后面的同名字段覆盖前面的，映射递归合并，列表整体替换。
- `gateway-catalog-data-id` 指向 `group-buy-market-gateway-catalog.json`，服务清单 DataId 从该总目录读取，不在 Go 代码里逐个写死。

支持 `${ENV}`、`${ENV:default}`、嵌套默认值。它们表示环境变量，不实现 Spring 属性引用或表达式引擎。网关主配置使用 `server`、`redis` 节点，不导入或适配 Java 公共 Redis 文件；Redis 的环境变量名称、默认值保持一致。**目前只读取 Redis 配置，不连接 Redis**。Java 服务的公共 Redis 配置不变，网关也不导入 MyBatis 等用不到的 Java 配置。

普通配置只在启动时读取，修改后重启网关。接口目录和清单动态监听，二者生命周期分开。新建的远端主配置位于 `deploy/nacos/configs/services/group-buy-market-gateway.yaml`，现有初始化器会按文件名导入，不需要修改脚本。

## 路由是怎么形成的

```text
总目录 Catalog → 各服务 Manifest → Route → 内存索引[HTTP 方法 + 路径]
```

`route/model.go` 的字段对应 Java `common.gateway` 契约。`schemaVersion` 是 JSON 格式版本，`releaseRevision` 是单服务发布批次，`dubboVersion` 是 RPC 接口版本；Nacos Group 和路由内的 Dubbo group 不是一回事。

`Watcher` 先监听再读取；回调只通知“发生变化”，单个同步流程重新读取当前总目录和清单，避免回调乱序直接覆盖路由。配置变化时重建整张索引，请求处理时只查本机 Map，不访问 Nacos。总目录增删服务时，相应增删订阅。

- 校验格式、必填字段、权限、零参数/单 DTO、固定路径、服务归属和重复路由。不接受缺失/null/重复字段或未知字段。
- 一个服务的清单是完整快照；高版本删掉的接口、总目录移除的服务都会从新表消失。
- 低批次不能覆盖当前高批次；同批次不同内容拒绝。回滚旧契约也必须使用更高批次。
- 全部校验成功后，原子切换只读路由表；读请求不与更新流程争抢 Map 写锁。
- 任一配置读取/校验失败时，整次更新不生效，保留上一份完整路由表并每 5 秒重试，直到恢复；不把配置删除或空文本当作合法的清空命令。
- `releaseRevision=0, routes=[]` 是未发布占位：允许网关启动，但打印待发布服务，相关接口暂不可用。正批次的 `routes=[]` 才表示已发布的空清单。
- 首次启动没有可用旧表，因此必要配置缺失或非法会停止启动；关闭 SDK 的普通磁盘快照回退。退出时取消所有监听并关闭 Nacos 客户端。

实例发现与负载均衡后续交给 Dubbo-Go；这些 JSON 不保存实例 IP。权限字段当前只解析、校验，不执行鉴权。HTTP 层只查表：未知接口返回 **404**，已注册接口返回 **501**，均为空响应体；不会调用后端或返回内部 RPC 元数据。

## 运行与构建

使用 Go 1.26.5 或更新版本，在本目录执行：

```powershell
go run ./cmd/gateway -config configs/bootstrap.yaml
go build -o gateway.exe ./cmd/gateway
go test ./...
```

启动前需运行 Nacos 并导入 `deploy/nacos/configs`，包括新增网关主配置、总目录及各服务占位清单。业务服务启动后会发布正式清单。初始化器只补缺失配置，不覆盖已有值。

Nacos SDK 固定为 `v2.3.5`，使用 Nacos 2.x+ 的配置客户端。除 HTTP 端口 8848 外，SDK 默认还需要访问服务端 gRPC 端口 9848；Docker 端口映射/容器网络要同时可达。`NACOS_SERVER_ADDR` 使用 `host:port`，不带 `http://`；Compose 中可设置为 `nacos:8848`。

默认 HTTP 地址为 `0.0.0.0:8080`，通过远端主配置的 `server.listen-address` 或其占位符 `GATEWAY_LISTEN_ADDRESS` 调整。`main` 加载配置和路由后创建 TCP 监听器，`http.Server` 负责 accept、连接 goroutine 和 HTTP 协议处理。

在 Auth 正式发布清单后可以验证：

```powershell
curl.exe -i -X POST http://127.0.0.1:8080/api/auth/login
# 501：找到路由，但尚未执行 RPC。
curl.exe -i http://127.0.0.1:8080/api/not-implemented
# 404：未注册的接口。
```

按 `Ctrl+C` 关闭：先停止接受新连接，再等待当前请求结束，最多等待 5 秒；超时后关闭剩余连接。请求头读取期限为 5 秒，空闲连接期限为 60 秒。

SDK 日志与缓存默认写入 `runtime/nacos`（已忽略），可通过 `NACOS_LOG_DIR`、`NACOS_CACHE_DIR` 改路径。不要记录或提交运行时缓存，其中可能包含配置内容。

## 本地验证

`go test ./...` 使用内存配置源和 SDK 替身，不需要启动 Nacos、Redis 或任何 Java 服务。覆盖实际部署 YAML/JSON、配置合并与占位符、契约校验、版本和删除语义、失败保留、监听增删、并发读表、HTTP 404/501 和优雅关闭。

支持 CGO 的环境可额外运行 `go test -race ./...`。真实 Nacos 的认证、网络重连与多进程发布仍需部署联调，单元测试不替代这些验证。
