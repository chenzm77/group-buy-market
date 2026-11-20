# 服务发布号与 RPC 契约共存约定

我们希望拿到服务名和发布号，就能确定服务导出哪一版 Dubbo 接口、网关读取哪份路由清单，以及 Java 调用方依赖哪份 API。每次发版都单独发布当版 API JAR 和完整路由清单。即使只修了一个 bug，两个版本的 DTO 字段完全一样，调用方也能在同一个进程里分别使用两版的接口和 DTO。

## 一个发布号怎么落到项目里

以 Auth 为例。第一列是仓库当前版本，第二列是假设将来发布的补丁版。

| 项目 | Auth `1.0.0` | Auth `1.0.1` |
|---|---|---|
| Maven 坐标（groupId 均为 `com.github.chenzm77`） | `group-buy-market-auth-api-v1.0.0:1.0.0` | `group-buy-market-auth-api-v1.0.1:1.0.1` |
| Java 接口 | `com.github.chenzm77.auth.api.v1_0_0.IAuthService` | `com.github.chenzm77.auth.api.v1_0_1.IAuthService` |
| 登录入参（相对于各自接口所在包） | `dto.PhoneCodeAuthRequestDTO` | `dto.PhoneCodeAuthRequestDTO` |
| Dubbo 导出与引用的 version | `1.0.0` | `1.0.1` |
| Nacos 路由清单 DataId | `group-buy-market-auth-gateway-api-1.0.0.json` | `group-buy-market-auth-gateway-api-1.0.1.json` |

**完整版本为什么在 Maven 坐标里写两次？** `artifactId` 带上发布号，让 Maven 可以把两个 JAR 同时放进调用方的 classpath。`version` 记录该制品的实际发布号。Java 类型另靠全限定名区分，所以接口和所属 DTO 一起进入版本包。Java 包名以 `v` 开头，发布号中的点写成一个下划线，连字符写成两个下划线。例如 `1.0.1-rc.1` 对应 `v1_0_1__rc_1`。

仓库目录仍叫 `group-buy-market-auth-api/`，它是存放当前源码的固定位置。发布出去的名字由模块 POM 的 `artifactId` 决定。服务父 POM 和接口上的 `VERSION` 都在源码中显式声明，契约测试逐服务核对它们与制品名、Java 包名的对应关系。[Auth API 模块](group-buy-market-auth/group-buy-market-auth-api/pom.xml) · [Auth 接口与 DTO](group-buy-market-auth/group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/v1_0_0/)

## 一个上游怎么同时调两版

假设一个上游要给 Auth 登录做灰度，它在自己的 POM 中同时依赖表里的两个坐标，再声明两个强类型引用。

```java
@DubboReference(version = com.github.chenzm77.auth.api.v1_0_0.IAuthService.VERSION)
private com.github.chenzm77.auth.api.v1_0_0.IAuthService stableAuth;

@DubboReference(version = com.github.chenzm77.auth.api.v1_0_1.IAuthService.VERSION)
private com.github.chenzm77.auth.api.v1_0_1.IAuthService canaryAuth;
```

灰度命中时，构造 `v1_0_1.dto.PhoneCodeAuthRequestDTO` 交给 `canaryAuth.login(...)`。其余请求使用 `v1_0_0` 的 DTO 和 `stableAuth`。两个 DTO 即使字段相同，也是不同的 Java 类型，传错会在编译时被发现。完成切换后，上游可以一起移除旧引用和旧依赖。只调用一个版本的服务始终只需引入那一版。

网关在入口选中服务版本后，直接使用该版路由清单里的接口全名、参数全名和 Dubbo 版本发起泛化调用。内部 RPC 的调用方则自己选择引用。当前 12 个服务的发布号都是 `1.0.0`；上面的双引用示例描述以后接入内部灰度时的写法。

## 下次发版改哪里

1. 提供方更新服务父 POM 的项目版本和各子模块的父版本引用。更新 API 的 `artifactId`、本服务内对该制品的依赖，以及接口上的 `VERSION`。将接口和 DTO 移到新版本包，更新本服务的导入。
2. 从该版源码构建服务与 API，将新坐标及所需父 POM 发布到制品仓库，保留已发布的旧坐标。同步更新本版部署的 OTel `service.version`。服务启动时沿用现有机制，用实际导出的接口发布本版路由并登记 catalog。
3. 需要接入新版的调用方显式添加新 API 坐标。灰度期间保留仍在使用的旧坐标、对应引用和可用的旧实例。网关入口的放量比例仍由 Nacos traffic 配置控制。
4. 更新网关契约测试模块对当前 API 的测试依赖与用例，运行 `mvn clean verify`。共享路由样例有变化时，也在 `group-buy-market-gateway/` 运行 `go test ./...`。[网关契约测试](group-buy-market-gateway-support/src/test/java/com/github/chenzm77/gateway/GatewayApiContractTest.java) · [路由发布细节](deploy/nacos/GATEWAY-API.md)
