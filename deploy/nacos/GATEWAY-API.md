# 网关接口目录：全项目接入说明

十二个业务服务沿用同一套注解、启动扫描、完整快照、发布批次、Nacos CAS 和有限重试机制。Go 网关现已实现这些契约的读取、订阅和内存路由查找，尚未执行鉴权或 RPC 调用；网关启动说明见 `group-buy-market-gateway/README.md`。本文主要说明 Java 端发布契约。

## 1. 公共代码与服务接线

| 位置 | 职责 |
| --- | --- |
| group-buy-market-common / common.gateway | 纯 Java 注解、HTTP 方法、PUBLIC / LOGIN / ADMIN、Route、Manifest |
| group-buy-market-gateway-support / com.github.chenzm77.gateway | 复用的 Scanner、Publisher、Configuration 和启动流程；普通 JAR，不独立部署 |
| 各服务 trigger.Application | 启动类通过 @Import(GatewayApiConfiguration.class) 显式导入公共配置 |
| 各服务 trigger.gateway | 一个注册入口，声明本服务名称和 RELEASE_REVISION，复用公共启动流程 |
| 各服务 api 接口方法 | 标注供网关调用的方法；内部 RPC 不加注解 |
| deploy/nacos/configs/gateway | 总目录及十二份版本 0 初始化占位 |

公共运行设施通过各服务 infrastructure 的依赖引入，不进入 Domain/Application，不引用任何业务服务实现。common 保持不依赖 Spring/Dubbo/Nacos。只有 gateway-support 的测试依赖各服务 API，用来检查全项目契约，没有生产依赖。

Scanner、Publisher 的逻辑来自 Order 已验证的实现，推广时不复制十二份。Route 和 Manifest 仍使用普通 Java class，不使用 record。各服务仍有自己的注册入口和发布批次，修改一个服务的注解只更新这个服务的清单。

各服务 @EnableDubbo 明确扫描自己的 trigger.rpc 包；Spring 扫描也保持本服务范围。扫描读取 ServiceBean 的接口和真实导出 URL，不扫描代理实现，也不重复手填 Dubbo group/version。

## 2. 对外边界

| 服务 | 路由数 | 访问要求 |
| --- | --- | --- |
| auth | 4 | PUBLIC |
| user | 7 | LOGIN |
| goods | 14 | PUBLIC / ADMIN |
| inventory | 0 | 纯内部 RPC，发布正批次空清单 |
| groupbuy | 0 | 纯内部 RPC，发布正批次空清单 |
| marketing | 1 | LOGIN |
| order | 3 | LOGIN |
| payment | 3 | LOGIN / PUBLIC |
| fulfillment | 3 | ADMIN |
| refund | 6 | LOGIN / ADMIN |
| search | 1 | PUBLIC |
| media | 4 | LOGIN |

合计 46 条 HTTP 路由。Inventory 和 Groupbuy 的现有接口分别供 Order、Goods 等内部服务使用，因此接入机制但不开放 HTTP。它们启动后会发布 releaseRevision=1、routes=[] 的有效清单；这不同于版本 0 的未初始化占位。

以下仍是内部 RPC：Order 创建决策查询；Inventory/Groupbuy/Marketing 的 TCC Try 和预留查询；Goods 索引快照；User 显式 userId/phone 的内部查询和注册；Marketing 券预览、券批量价格及显式 userId 券查询；Payment 的 refundPayment。不能因为方法已有 RPC 就自动暴露为 HTTP。

### 权限含义

- PUBLIC：网关不要求有效登录 Session。商品详情和搜索仍允许携带已验证的可选身份，以返回个人券信息。
- LOGIN：有效的普通用户或管理员登录，但仍须满足业务数据归属。
- ADMIN：有效管理员身份。Goods 配置管理、履约操作和退单审核/执行只走管理员入口。

注解只发布要求；后续网关负责实际 Session/角色检查、移除客户端伪造身份 Header、向可信 RpcContext attachment 写入身份。Dubbo 端口只能在可信内部网络开放，注解不能防止绕开网关的直接 RPC 调用。

### 本次接入所需的小适配

User 地址更新/删除/默认设置统一为单 DTO 入口，原有双参数和单 Long 参数的 RPC 签名已删除，不再保留转调重载。更新 DTO 包含 addressId；删除与默认设置使用 AddressIdRequestDTO。RPC 直接委托原 Application/Domain 逻辑，现有地址归属判断不变，不添加网关专用领域规则。

Marketing.draw 不再相信请求 DTO 的 userId，统一以受信 RPC 上下文覆盖领奖身份。显式 userId 的内部券/TCC 接口仍保留原约定。

Payment.queryPayment 增加关联订单的归属校验；查询 paymentNo 时以支付单真实关联的 orderId 校验，不相信额外提交的 orderId。用户身份由 Payment 的只读 Order ACL 转发，调用后恢复客户端 attachment。

Refund 用户申请通过只读 Order ACL 验证订单归属；查询和退货发货由退单聚合 assertOwner 验证归属；审批人的 ID 取可信上下文。系统退款仍使用原内部 apply，不要求交互式登录，不改变 MQ 系统退款链路或退单状态机。

## 3. Nacos 存放位置与格式

Namespace ID：group-buy-market-dev。Group：GROUP_BUY_MARKET。可用原 NACOS_* 环境变量覆盖，密钥不入仓库。

总目录 DataId 固定为 group-buy-market-gateway-catalog.json，包含 schemaVersion 和十二个服务清单的 dataIds。总目录由 deploy 管理，业务实例不修改。

服务清单 DataId：group-buy-market-<service>-gateway-api.json。格式不变：

```json
{
  "schemaVersion": 1,
  "serviceName": "group-buy-market-order",
  "releaseRevision": 1,
  "routes": [
    {
      "path": "/api/orders/create",
      "httpMethod": "POST",
      "access": "LOGIN",
      "interfaceName": "com.github.chenzm77.order.api.IOrderService",
      "dubboGroup": "",
      "dubboVersion": "1.0.0",
      "methodName": "createOrder",
      "parameterTypes": ["com.github.chenzm77.order.api.dto.CreateOrderCommandDTO"]
    }
  ]
}
```

上例只展示一条路由，Order 实际发布三条。schemaVersion 是 JSON 结构版本；releaseRevision 是清单发布批次；dubboVersion 是 RPC 接口版本。三者互不代替。dubboGroup 也不等于 Nacos 配置 Group。

服务初始文件都是 schemaVersion=1、releaseRevision=0、routes=[]。现有 init-nacos.sh 递归导入 JSON，先运行初始化器，再启动服务。占位避免首次创建时空 MD5 缺乏条件写保护；发布器不使用无条件覆盖来创建缺失清单。

初始化器默认只创建缺失项，不覆盖已经发布的内容。已有 Nacos 实例推广本次接入时，要先通过 Web 控制台把总目录更新为包含十二个 DataId；不要把已经发布的服务清单覆盖成版本 0。仅重新运行“跳过已有项”的初始化器不会自动更新已有总目录。

## 4. 发布规则与失败范围

服务启动时收到本容器的 ApplicationReadyEvent，扫描实际 ServiceBean，生成整份 Manifest，然后调用 Publisher。每个实例只触发一次，不增加后台定时上报。

- 本地批次更低：SKIPPED_NEWER_REVISION，WARN 说明跳过，不覆盖新清单。
- 批次和内容都相同：ALREADY_CURRENT，不重复写入。
- 批次相同但内容不同：停止发布，ERROR 提示必须推进批次，不让“最后启动者说了算”。
- 本地批次更高：基于刚读取内容的 UTF-8 MD5 执行 Nacos CAS，替换完整清单。
- CAS 冲突或通信异常：重新读取并有限重试。ACK 丢失时通过读取同一清单确认已成功。

默认读取超时 3000ms，最多三次尝试，间隔 200ms。不存在选主、分布式锁或实例时间戳。服务实例退出只释放已创建的客户端，不删除接口清单。

扫描/发布/客户端创建失败由注册入口记录 ERROR，不向外传播终止业务服务启动，也不误报 ready。出错时不跳过坏路由后发布部分清单，避免误删原有效路由。失败后修复并重启即可再次注册；没有新增后台无限重试。

业务服务已启动不代表 HTTP 路由已更新。首次失败可能没有可用路由；更新失败可能仍保留旧清单。请检查日志和 Nacos 内容。Dubbo 注册中心、数据库、Sentinel 等原有启动要求不因本机制改变。

每个服务的 RELEASE_REVISION 当前为 1。接口路径、HTTP 方法、权限、参数签名、RPC group/version 变化时随制品递增；纯内部改动可不递增。回滚也用更高批次发布旧契约，不回退数字。仍按项目约定停止整服务旧版本后启用新版本，不承诺混合版本灰度。

## 5. 网关读取和特殊路径约定

网关读取固定总目录，再读取并监听每个服务清单。按 HTTP 方法 + 固定路径建内存索引，校验跨服务冲突；每次替换某个服务的整个快照，删除的接口要从索引移除。先校验再原子切换，新内容非法时保留上一份有效清单。Nacos 暂时不可达不主动清空缓存。

实例发现和负载均衡仍由 Dubbo SDK 完成，清单不保存 IP。泛化调用使用 interfaceName、dubboGroup、dubboVersion、methodName、parameterTypes，不依赖服务 API JAR。

第一版仍只支持固定路径、零参数或一个业务 DTO。GET 由 query 参数构造 DTO，其余通用入口由 JSON body 构造 DTO。路径变量和多 RPC 参数不在本版通用绑定范围。参数扫描不要求 Serializable，但实际 RPC 序列化仍按 Dubbo 配置执行。

特殊处理不扩展注解字段，留在网关代码中：

- login / refresh：把 Auth 返回 credential 写为安全 Cookie，不把敏感凭据按普通对象直接暴露；前后处理按 Auth 现有契约实现。
- refresh：PUBLIC 是“不要求旧 Session 有效”，不是“不验证身份”；网关转发 refresh Cookie，Auth 验证 refreshToken。
- logout：PUBLIC 允许登录已过期时仍清理 Cookie，转发现有凭据并执行幂等注销。
- handleAlipayNotify：PUBLIC 允许支付宝回调；网关把表单参数组装到 AlipayNotifyCommandDTO.params，Payment 负责验签。成功响应为支付宝要求的纯文本 success，不套通用 JSON；失败响应也按回调协议处理。
- 通用成功值/异常仍沿用共享 AppException 和 ErrorCategory，不给 RPC 增加 Result 包装。

PUBLIC / LOGIN / ADMIN 不代替验证码冷却、回调验签、资源归属或敏感字段输出处理。这里不开发 Cookie、表单绑定、统一 HTTP 异常处理或业务限流；它们是未来网关的执行职责。

## 6. 完整路由清单

| 服务 | HTTP | 固定路径 | 访问要求 | RPC 方法 |
| --- | --- | --- | --- | --- |
| auth | POST | /api/auth/verify-code | PUBLIC | sendVerifyCode |
| auth | POST | /api/auth/login | PUBLIC | login |
| auth | POST | /api/auth/refresh | PUBLIC | refresh |
| auth | POST | /api/auth/logout | PUBLIC | logout |
| user | GET | /api/users/profile | LOGIN | getProfile |
| user | PATCH | /api/users/profile | LOGIN | updateProfile |
| user | GET | /api/users/addresses | LOGIN | listAddresses |
| user | POST | /api/users/addresses | LOGIN | addAddress |
| user | PUT | /api/users/addresses/update | LOGIN | updateAddress |
| user | DELETE | /api/users/addresses/delete | LOGIN | deleteAddress |
| user | POST | /api/users/addresses/default | LOGIN | setDefaultAddress |
| goods | GET | /api/goods/detail | PUBLIC | queryProductDetail |
| goods | POST | /api/admin/goods/spus/create | ADMIN | createSpu |
| goods | PUT | /api/admin/goods/spus/update | ADMIN | updateSpu |
| goods | PUT | /api/admin/goods/spus/specs | ADMIN | replaceSpuSpecs |
| goods | DELETE | /api/admin/goods/spus/delete | ADMIN | deleteSpu |
| goods | POST | /api/admin/goods/skus/create | ADMIN | createSku |
| goods | PUT | /api/admin/goods/skus/update | ADMIN | updateSku |
| goods | DELETE | /api/admin/goods/skus/delete | ADMIN | deleteSku |
| goods | POST | /api/admin/goods/activities/create | ADMIN | createActivity |
| goods | PUT | /api/admin/goods/activities/update | ADMIN | updateActivity |
| goods | DELETE | /api/admin/goods/activities/delete | ADMIN | deleteActivity |
| goods | POST | /api/admin/goods/activity-items/create | ADMIN | createActivityItem |
| goods | PUT | /api/admin/goods/activity-items/update | ADMIN | updateActivityItem |
| goods | DELETE | /api/admin/goods/activity-items/delete | ADMIN | deleteActivityItem |
| marketing | POST | /api/marketing/draw | LOGIN | draw |
| order | POST | /api/orders/create | LOGIN | createOrder |
| order | GET | /api/orders/detail | LOGIN | queryOrder |
| order | POST | /api/orders/cancel | LOGIN | cancelOrder |
| payment | POST | /api/payments/create | LOGIN | createPayment |
| payment | GET | /api/payments/detail | LOGIN | queryPayment |
| payment | POST | /api/payments/alipay/notify | PUBLIC | handleAlipayNotify |
| fulfillment | POST | /api/admin/fulfillments/ship | ADMIN | shipFulfillment |
| fulfillment | POST | /api/admin/fulfillments/arrive | ADMIN | arriveFulfillment |
| fulfillment | GET | /api/admin/fulfillments/detail | ADMIN | queryFulfillment |
| refund | POST | /api/refunds/apply | LOGIN | applyForRefundOrder |
| refund | POST | /api/admin/refunds/approve | ADMIN | approveRefund |
| refund | POST | /api/admin/refunds/reject | ADMIN | rejectRefund |
| refund | POST | /api/refunds/ship | LOGIN | shipRefundGoods |
| refund | POST | /api/admin/refunds/execute | ADMIN | executeRefund |
| refund | GET | /api/refunds/detail | LOGIN | queryRefund |
| search | GET | /api/search/products | PUBLIC | searchProducts |
| media | POST | /api/media/uploads/create | LOGIN | createUpload |
| media | POST | /api/media/uploads/confirm | LOGIN | confirmUpload |
| media | POST | /api/media/download-url | LOGIN | createDownloadUrl |
| media | DELETE | /api/media/assets/delete | LOGIN | deleteAsset |

## 7. 验证与运行

根目录运行 mvn clean test，覆盖公共发布器的版本/CAS/重试、十二个真实接口契约、跨服务重复路由、十二个服务的实际配置及注册入口接线、显式关闭、原 Order 的非致命失败收口，以及新增对外入口的身份和归属校验。

本次测试使用 mock Nacos 端点和 mock ServiceBean，不启动数据库、真实 Nacos 或 HTTP 网关。部署时仍需验证初始化导入、实际 Dubbo 导出 URL、启动发布和网关监听。
