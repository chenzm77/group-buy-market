# 公共异常契约

`group-buy-market-common` 是一个普通 JAR，不是独立服务。公共异常为 `AppException` 和 `ErrorCategory`；`common.gateway` 另外提供纯 Java 的网关注解、访问枚举和接口清单模型，仍不依赖 Spring、Dubbo 或任何业务服务。可复用的扫描与发布实现放在普通技术 JAR `group-buy-market-gateway-support`，各服务 infrastructure 显式引入，各服务 trigger 保留自己的启动入口与发布批次。全项目接入说明见 `deploy/nacos/GATEWAY-API.md`。

## 一、统一规则

成功直接返回业务对象；失败抛出公共 `AppException`。RPC 不增加 `Result<T>` 包装，各服务不再定义自己的 AppException 或异常子类。

业务错误码和提示仍放在各服务自己的 `ResponseCode` 中。抛异常时明确提供三个字段，不通过错误码推测分类：

```java
throw new AppException(
        ResponseCode.STOCK_INSUFFICIENT.getCode(),
        ResponseCode.STOCK_INSUFFICIENT.getInfo(),
        ResponseCode.STOCK_INSUFFICIENT.getCategory());
```

`code` 是业务错误码，`info` 是允许返回给调用者的提示，`category` 是整个项目统一的错误分类。未知异常的内部堆栈和敏感细节只进入日志，不写进对外提示。

各服务的 types 模块依赖 common，其余模块通过 types 获取公共异常。未来网关直接依赖 common，不需要为了捕获异常依赖各服务的 API 包。

在根工程构建某个服务时使用 Maven 的 `-am`，一起构建 common；如果离开根工程单独构建服务，则需要先把 common 发布或安装到 Maven 仓库。它是普通公共依赖，不随业务服务启动。

## 二、Dubbo 怎样传递

所有公开 RPC 接口都显式声明 `throws AppException`，即使它是运行时异常。这使 Dubbo 内置 ExceptionFilter 知道它是接口允许返回的异常，避免因公共异常和接口位于不同 JAR 而将其包装成 RuntimeException。

服务自己的 Provider Filter 负责在响应完成后处理异常：公共 AppException 原样保留，未知故障记录原始日志后转换为公共 AppException。使用响应回调是为了兼容 Dubbo 的异步响应；不能刚调用完就假设响应已完成。

项目统一使用 Dubbo 3。所有服务入口在初始化 Dubbo 前执行：

```java
System.setProperty("dubbo.compact.enable", "false");
```

这是关闭 Dubbo 2 的旧版兼容路径，不是关闭泛化调用。旧版泛化异常包装可能丢掉自定义字段。未来网关也必须在初始化 Dubbo SDK 前设置此项，或使用启动参数 `-Ddubbo.compact.enable=false`。

调用方可以直接捕获公共异常：

```java
try {
    Object value = genericService.$invoke(method, parameterTypes, arguments);
    // 正常业务对象，不是 Result<T>。
} catch (AppException error) {
    // 根据 category 决定 HTTP 状态，code/info 写入响应体。
}
```

节点不可达、网络超时等通信故障仍可能由调用方 SDK 抛出 `RpcException`：不存在提供者业务响应时，不能假装收到了远端 AppException。网关还需要把这些本地通信故障收口为安全的 UNAVAILABLE 错误。本次没有创建网关，也没有伪造成功响应。

普通类型调用和泛化调用必须遵循同一异常契约。中间服务不需要处理的 AppException 直接向上传播；需要处理时可以 catch，并按自己的用例做补偿或明确改写，不做无意义的 ACL 翻译。

## 三、Order TCC

已移除 `OrderCreationBusinessException` 和 `PriceChangedException`。计价不一致使用公共 `AppException`，错误码为 `PRICE_CHANGED`；最新价格通过重新查询获取，不塞进专用异常子类。

创建订单仍必须区分“参与者明确拒绝预占”和“执行结果未知”。这不是异常类型的区别，而是流程决策：

- 当前 Try 步骤返回已约定的明确拒绝码：持久化终止决定，Outbox 发布取消通知，再原样抛出公共异常。
- 超时、不可用、未知码、响应不匹配、租约丢失或本地提交失败：不误发 Cancel，保留流程的恢复路径，错误继续向上传播。
- 错误码属于参与者接口契约，不能脱离当前步骤判断；库存和拼团可以有相同数字码，但业务意义不同。

流程表、租约、资源幂等、恢复任务和 Outbox 没有被删除，改变的是它们对异常子类和 ACL 翻译的依赖。

## 四、网关映射约定

| category | HTTP 状态 |
| --- | --- |
| INVALID_ARGUMENT | 400 |
| UNAUTHENTICATED | 401 |
| FORBIDDEN | 403 |
| NOT_FOUND | 404 |
| CONFLICT | 409 |
| INTERNAL | 500 |
| UNAVAILABLE | 503 |

HTTP 状态不从业务 code 中解析。`SUCCESS` 为已有 ResponseCode 的成功分类，正常 RPC 返回不携带异常；不要用 SUCCESS 构造失败响应。

## 五、验证

根目录执行 `mvn test`。公共模块包含异常字段和 Java 序列化测试，以及 fastjson2 / hessian2 的真实 TCP 泛化调用测试；Order 包含异常原样传播与 TCC 决策测试。

项目尚未上线，本次是源码级契约切换，部署时所有参与服务及未来网关必须使用同一公共异常版本，不与旧私有异常混用。
