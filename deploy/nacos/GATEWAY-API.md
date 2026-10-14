# 网关接口目录：Order 首个接入样例

本次只接入 Order，未开发网关、未把其他服务全部开放为 HTTP，也未引入分布式锁、主节点选举或新的部署组件。

## 1. 接口边界和权限

`GatewayApi` 标在 `IOrderService` 的方法上。注解只声明路径、HTTP 方法和访问要求，目标 Dubbo 接口、方法、参数类型、group/version 由扫描器获取。

| RPC 方法 | HTTP | 路径 | 访问要求 |
| --- | --- | --- | --- |
| createOrder | POST | /api/orders/create | LOGIN |
| queryOrder | GET | /api/orders/detail | LOGIN |
| cancelOrder | POST | /api/orders/cancel | LOGIN |
| queryOrderCreationDecision | 不开放 | 无 | 内部参与者对账，不加注解 |

项目身份仍只有 `USER` / `ADMIN`。`PUBLIC` 允许匿名；`LOGIN` 要求已登录的 USER 或 ADMIN；`ADMIN` 要求管理员。普通登录权限不意味着可以访问其他用户的数据。

当前 Order 三个接口都是 LOGIN，没有新增管理员订单查询接口。查询和取消都校验订单归属：RPC 从可信 `RpcContext` 获取 userId，Application 委托 Domain，聚合的 `assertOwner` 执行规则。归属不符返回公共 AppException（1003 / FORBIDDEN）。内部 TCC 查询和状态推进仍使用原有 getOrder，不受用户查询规则影响。

本次发布的是权限要求，实际 Session 校验、拒绝 HTTP 请求和过滤客户端伪造的身份 Header，由后续网关实现。业务服务应只在可信内部网络开放 Dubbo，不能把接收到的 attachment 当作对任意公网调用者的身份验证。

第一版只支持固定路径，以及零参数或一个业务 DTO。扫描元信息不要求 DTO 实现 Java Serializable；实际 RPC 序列化仍由项目的 Dubbo 配置决定。GET 从 query 参数构造 DTO，POST/PUT/PATCH/DELETE 从 JSON body 构造 DTO；实际绑定器由后续网关实现。路径变量、多个 RPC 参数、原始 Map/List/Long 参数不在这一版的通用绑定范围，扫描时会明确拒绝。Cookie、支付回调等特殊处理也不塞进注解。

## 2. 代码放在哪里

| 位置 | 职责 |
| --- | --- |
| common.gateway | 纯 Java 注解、枚举、清单模型；不依赖 Spring/Nacos/Dubbo |
| order-api / IOrderService | 对外接口的 HTTP 契约 |
| infrastructure.gateway / GatewayApiScanner | 读取 ServiceBean 的接口及真实导出 URL，校验并生成快照 |
| infrastructure.gateway / NacosGatewayApiPublisher | JSON 编解码、版本比较、CAS、有限重试 |
| infrastructure.gateway / GatewayApiConfiguration | Nacos 客户端和发布器装配 |
| trigger.gateway / OrderGatewayApiRegistration | ApplicationReadyEvent 入口，扫描后统一发布 |

这是启动期技术设施，不是下单用例，不进入 Domain/Application，不使用 MQ 或 Outbox。

GatewayRoute 与 GatewayApiManifest 使用普通 Java class，显式定义字段、构造方法、getter 和内容比较方法，不使用 record。代码以项目熟悉的写法和可读性为优先，不为缩短代码引入额外的语法理解负担。

扫描通过 Dubbo ServiceBean 获取接口上的注解，不读取实现对象的代理类，也不再次手填 group/version。仅支持当前项目的 dubbo 协议导出；标注接口尚未导出或导出坐标冲突时明确失败，不发布不完整结果。延迟/异步导出、灰度和混合版本部署不属于本样例支持范围。

Order 的 `@EnableDubbo` 同时明确指定 `com.github.chenzm77.order.trigger.rpc`。Dubbo 注解扫描不能依赖 Spring 的 scanBasePackages：不显式指定时，其默认包是启动配置类所在的 app 包，可能漏掉位于 trigger 的 RPC 实现。本次只收口 Order 的导出扫描，其他服务接入时再复核。

## 3. Nacos 坐标与初始化

沿用 Namespace ID `group-buy-market-dev` 和 Group `GROUP_BUY_MARKET`。

| DataId | 所有者 | 用途 |
| --- | --- | --- |
| group-buy-market-gateway-catalog.json | deploy / 运维 | 告诉网关各服务清单的位置；当前仅列 Order |
| group-buy-market-order-gateway-api.json | Order 启动发布器 | Order 的完整接口快照 |

两个初始文件放在 `deploy/nacos/configs/gateway/`。现有 init-nacos.sh 会递归导入 JSON，无需新增脚本。目录分类不进入 DataId。

Order 的初始文件仅包含 `schemaVersion=1`、服务名、`releaseRevision=0`、`routes=[]`。它不是已就绪的接口清单，不能据此开放 HTTP。第一次启动会将它 CAS 替换为真实扫描结果。版本 0 空文件的目的，是避免首次创建时空 MD5 不具备“仅不存在才创建”的条件写语义。

初始化脚本仍只创建缺失配置，不覆盖已有配置。因此再次运行脚本不会把 Order 已发布的目录清空。不要手改已生成的服务清单；更改代码注解并推进发布批次。目录清单可按实际接入的服务调整，但业务实例不修改这个总目录。

## 4. 多实例和版本替换

Order 的发布批次固定在 `OrderGatewayApiRegistration.RELEASE_REVISION`，目前为 1。它不从动态配置读取，不等于 Dubbo 接口 version，也不等于 JSON schemaVersion。接口路径、方法、访问权限、参数或导出坐标变化时推进批次；同一批次的实例必须使用同一契约。纯业务内部改动且契约不变时，可以保持原批次。

发布器每次读取当前清单：

- 本地批次低于当前批次：返回 SKIPPED_NEWER_REVISION，记录跳过原因，不覆盖新清单，也不阻止业务服务启动。
- 批次相同且内容相同：跳过，视为成功；格式和路由输入顺序不影响语义比较。
- 批次相同但内容不同：停止本次发布，由注册入口记录错误，不能让“最后启动的实例说了算”。
- 本地批次更高：使用原始内容的 UTF-8 MD5 做 Nacos CAS，替换完整清单。

CAS 冲突重新读取，成功者与其他实例收敛到同一清单。网络 ACK 丢失也重新读取：如果已经是同一份清单，就不重复覆盖。默认最多 3 次尝试，重试间隔 200ms，读取超时 3000ms；配置缺失、格式错误和版本冲突不盲目重试或覆盖。

例：版本 1 清单有创建/查询/取消，版本 2 删除取消，则版本 2 发布的是仅有创建/查询的完整数组，不是“删除取消”的增量。也允许正批次发布空数组，表达有意移除全部对外接口。

按项目约定，整服务停旧版本，再启动新版本；不承诺混合版本滚动发布期间的路由与实例一致性。回滚旧代码也作为新的发布批次发布，例如 1 → 2 → 3，而不是拿批次 1 去覆盖批次 2。

实例退出只关闭客户端，不删除清单；实例存活性归 Dubbo 注册中心处理。

## 5. 运行配置与启动顺序

Order 本地 application.yml 与 deploy 的 Order 主配置都增加了 `gateway-api`。连接坐标沿用 NACOS_SERVER_ADDR、NACOS_NAMESPACE、NACOS_GROUP 和可选的 NACOS_USERNAME/NACOS_PASSWORD，不提交真实密钥。

`GATEWAY_API_ENABLED` 默认 true；显式设置 false 可以关闭本次发布设施，不会关闭原有 Dubbo 注册或 Sentinel。

运行顺序：

1. 启动 Nacos，执行现有 init-nacos.sh，确认目录和 Order 版本 0 占位已存在。
2. 启动 Order 所需的现有依赖和 Order 本身。
3. ApplicationReadyEvent 触发一次扫描发布，日志记录 DataId、批次、路由条数和发布结果。
4. 在 Nacos 确认 Order 已变成批次 1，包含三条路由，无内部 queryOrderCreationDecision。
5. 再启动相同实例，确认结果 ALREADY_CURRENT，清单不产生实例 IP、时间戳等变化。

目录注册是启动期辅助工作，不作为业务服务启动的硬性条件。扫描或发布失败由注册入口统一记录 ERROR（包含异常原因、服务名和批次），不向 Spring Boot 传播，不伪装成目录已就绪，也不覆盖 Nacos 原有清单。遇到错误仍停止整份清单的发布，不跳过错误路由后发布部分快照。旧批次跳过使用 WARN，与成功的 PUBLISHED / ALREADY_CURRENT 日志区分。

专用发布器及 Nacos 客户端延迟到首次发布时创建，客户端创建或发布参数配置错误也在注册入口收口。容器关闭时释放已创建的客户端。仅保留重试次数至少 1、间隔非负等必要检查，不设置人为的次数/间隔上限。

同一实例只触发一次注册，发布器仍进行有限重试；失败后没有新增后台重试任务，修复配置或代码后重启实例即可重新注册。业务服务继续运行不代表网关已经获得最新清单，首次发布失败时 HTTP 路由可能尚不可用，后续更新失败时可能仍保留旧清单，需要查看日志及 Nacos 内容确认。这里不是请求期 Nacos 调用，不增加创建订单的执行链路，也不改变 Dubbo 注册中心或 Sentinel 原有的启动要求。

## 6. 后续网关的读取约定（尚未实现网关）

网关启动只需要知道目录的固定 DataId、Namespace 和 Group。读取目录后，对列出的服务清单获取初始内容并注册监听。

- 初始清单缺失、非法或仍是批次 0：不认为网关已就绪。
- 用 HTTP 方法 + 路径建索引，校验跨服务重复路由。
- 保存各服务完整快照；更新时替换该服务的整份快照，再重建总索引，不能只 put 新条目。
- 先解析、校验，再原子替换总索引；更新非法时保留上一份有效索引，旧通知不能覆盖更高批次。
- 目录新增项需增加订阅，移除项需移除其路由和监听。
- 请求期只读内存；Nacos 短暂不可达不清空已加载的有效路由。
- 服务方法仅是调用目标，实例发现、负载均衡仍交给 Dubbo SDK。

## 7. 验证范围

根目录可执行：

```text
mvn -pl group-buy-market-order/group-buy-market-order-trigger -am test
```

单元测试覆盖注解边界、实际导出坐标、重复路由、非法签名、普通 DTO 扫描、同版幂等、旧版跳过、同版内容冲突、CAS 并发收敛、ACK 丢失、完整替换、有限重试、Spring Ready 事件、扫描/发布/客户端创建失败不终止启动且不误报成功、显式关闭以及订单归属校验。测试以 mock Nacos ConfigService 模拟网络端点，不需要实际 Nacos。

本次没有启动真实 Nacos / 数据库 / 网关，真实导入、实际服务启动发布和网关订阅仍需在部署环境联调。
