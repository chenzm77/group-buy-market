# 微服务通信组织方式全景笔记：从 HTTP API、RPC 到双入口

整理日期：2026-11-16

## 一、我为什么非得把这个东西重新想一遍

我是在梳理自己的 Go 网关时，越来越觉得这件事有必要想清楚的。

我们的业务服务用 Java，通过 Dubbo 暴露接口。外部发来的却是 HTTP 请求。于是网关需要找到目标服务、选择版本、提取参数、组织 Dubbo 泛化调用，再把结果或者异常转回 HTTP 响应。

流程我其实已经知道了，但我还是会产生一些质疑：

- 为什么网关需要承担这么多工作？
- 如果服务本身提供 HTTP API，这些参数转换是不是就不用做了？
- gRPC 既然基于 HTTP/2，为什么不能直接识别前端发来的 HTTP 请求？
- 如果普通 HTTP API 加上一套调用组件就能组织微服务，那 RPC 框架到底还贡献了什么？
- 能不能既有 HTTP API 的通用性，又有统一框架的调用体验？
- 如果这些能力现成网关也能做，我们自己开发 Go 网关的价值又在哪里？

我不想最后只记住“Dubbo 适合这个、gRPC 适合那个、Spring Cloud 又是一套方案”。这样还是在记产品，没有把它们背后的组织方式想明白。

**我真正想提取的是一个范式：服务拆开以后，大家凭什么能够相互调用，这些工作分别由谁承担，几种组织方式又把复杂度放在了哪里。**

这份笔记主要讨论服务间的同步调用，以及外部 HTTP 请求如何进入这套系统。微服务为什么要独立部署、独立扩容、独立回滚，已经在[《微服务架构的本质》](/Users/zhemengchen/group-buy-market/微服务架构的本质-从CI阻塞到独立生命周期.md)里展开；异步消息的契约与协作，另见[《MQ 通信与契约全景》](/Users/zhemengchen/group-buy-market/group-buy-market-v2.1-MQ通信与契约全景.md)。这些认识是接在一起的。

## 二、先回到最朴素的问题：A 怎么让 B 做一件事

假设 Order 服务要向 User 服务查询用户 123。

在同一个进程里，这可能就是一次方法调用。拆成两个服务以后，需要先解决这些事情：

| 问题 | 需要约定或者实现的内容 |
| --- | --- |
| 我想调用谁？ | 逻辑服务或者远端服务接口的身份 |
| 这个服务在哪里？ | 目标节点的网络地址，以及如何获得和更新地址 |
| 它有多个节点，我选哪个？ | 负载均衡、版本或标签筛选等规则 |
| 我希望它做什么？ | HTTP 操作，或者某个 RPC 服务方法 |
| 参数怎么表达？ | 字段、类型、含义，以及报文里的编码方式 |
| 对方怎么执行？ | 接收报文、定位处理方法、解析参数、调用业务实现 |
| 结果怎么回来？ | 响应格式、错误语义，以及调用方的解码方式 |
| 调用不顺利时怎么办？ | 超时、取消、重试、故障处理和观测 |

这些事情始终存在。不同工具会替我们完成其中不同的部分。

**服务之间能不能对接，首先取决于双方是否遵守相同的契约。** 这份契约可以由 HTTP API 表达，可以由 Java 接口表达，也可以由 `.proto` 这样的接口描述文件表达。

我之前有一个认识是对的：契约不一定意味着共享一个对象类。

Java 可以定义自己的 `UserDTO`，Go 可以定义自己的 `User` 结构体。只要双方对线上传递的字段、类型和含义达成一致，就可以对接。共享代码和共享通信契约，是两件可以分别选择的事情。

这轮讨论又让我补清了一点：**有契约，不等于一定有一份共享的契约文件。** 双方可以照着接口说明手写对应代码，也可以共享 Java API 包，或者从同一份 IDL 生成各语言代码。它们同步约定的方式不同，双方仍然必须对调用内容达成一致。

## 三、之前为什么越聊越绕：我把不同层面的东西放在一起比较了

| 名词 | 它主要在回答什么问题 |
| --- | --- |
| HTTP/1.1、HTTP/2 | 请求和响应按照什么通信规则交换 |
| REST | 接口如何围绕资源和统一操作等约束来设计 |
| JSON、Protobuf、Hessian2 | 结构化数据如何编码和解码 |
| Java API 包、`.proto`、OpenAPI 文档 | 接口与数据约定最初写在哪里，怎样分发给调用双方 |
| 代码生成器 | 怎样把接口声明变成本语言的模型、客户端和服务端接口代码 |
| HTTP 客户端、HTTP 服务端 | 谁负责发送、接收和处理 HTTP 请求 |
| Feign | 如何把 Java 接口方法映射成 HTTP 客户端调用 |
| Dubbo、gRPC | 如何围绕远端服务与方法组织契约、通信和调用机制 |
| Spring Cloud | 如何通过一组组件提供发现、负载均衡、配置等分布式能力 |
| API 网关 | 外部调用通过什么入口访问后端 API，入口承担哪些公共和适配工作 |

这些东西有的能够替换，有的能够叠加，有的本来就不在同一个范围。

比如 HTTP/2 和 Protobuf 可以配合使用，HTTP/2 和 JSON 也可以配合使用。HTTP API 可以由不同团队分别实现，也可以由统一的契约和生成工具组织起来。

“RPC”这个词还有宽窄不同的使用语境。广义上，通过 HTTP 完成一个远程操作也可以具有 RPC 的调用形式。我们后面比较的“RPC 框架路线”，主要指 Dubbo、gRPC 这类围绕服务方法组织调用的具体方案。

**如果一会儿在讨论远程调用这个广义概念，一会儿又在讨论某类框架的具体契约，就很容易越说越乱。**

## 四、第一条路线：直接用 HTTP API 组织服务调用

### 4.1 这是一个独立范式

我后来反复强调的一句话是：

> 这不是非得叫“Spring Cloud 加 HTTP 客户端”。它是一套独立的范式。

这套范式的核心很清楚：

- 契约通过 HTTP 方法、路径、参数位置、出入参格式和业务含义来表达。
- 通信通过 HTTP 实现。
- 各语言的 HTTP 服务端框架接收请求，定位处理逻辑，完成参数绑定与响应编码。
- 调用方使用能够遵守上述约定的客户端发送请求。

Java 可以使用 Spring MVC 或 WebFlux，Go 可以使用 `net/http` 或 Gin，其他语言也可以使用各自的框架。替换某个实现工具，并不改变这套范式。

HTTP API 也不必严格采用 REST 风格。下面两个接口都可以通过 HTTP 客户端调用：

```http
GET /users/123
```

```http
POST /user/getById
Content-Type: application/json

{"id":123}
```

第二个是动作风格的接口，但不影响它成为一套可用的 HTTP 调用契约。

### 4.2 一次调用到底怎么走

下面的路径和端口都是帮助理解的示例，不是我们当前项目的实际接口配置。

Order 想查询用户 123，它需要知道目标服务是 `user-service`，接口是 `GET /users/{id}`，成功和失败的响应分别是什么。

```mermaid
flowchart LR
    A["Order 的调用代码"] --> C["HTTP 调用客户端"]
    C --> S["选择 user-service 的节点"]
    S --> H["User 的 HTTP Server"]
    H --> R["GET /users/123 对应的处理入口"]
    R --> B["查询用户的业务实现"]
```

服务发现负责找到节点，负载均衡负责选节点，服务端 HTTP 路由负责定位操作。这几种“找到目标”，发生在不同的位置。

注册中心主要表达服务实例在哪里，不会因为登记了 `user-service`，就自动告诉 Order 查询用户的参数和响应是什么。

实际调用也通常不是每次现去注册中心查询。服务发现组件可以维护实例列表，监听或定期获取变化；请求再使用这份列表选择节点。服务发现也可以借助 DNS、部署平台或其他机制完成，并不只有注册中心一种形式。

**只要通信契约一致，这套方式完全可以组织异构微服务。大家使用什么语言，不是能否互通的根本障碍。**

### 4.3 能互通，并不等于业务代码应该手写整套调用过程

我当时追问的一个点其实非常重要：

> 普通 HTTP 客户端和能够很好实现服务调用的客户端，中间还有距离吧？

确实有距离。

一个基础 HTTP 客户端能够发送请求，并不意味着它已经知道我们的注册中心、服务名、节点选择规则、错误格式和追踪规范。

如果每个调用点都自己拼路径、查节点、选地址、编码参数、解析结果，那调用处就会堆积大量重复逻辑。

因此，这套范式同样需要更上层的调用组件。它可以在初始化时装配服务发现、负载均衡、连接配置、超时和中间件，业务代码只调用已经声明或者生成的方法。

**使用 HTTP API，不要求调用者退回到手写网络请求。**

## 五、Feign 到底替调用方做了什么

以 Spring Cloud OpenFeign 为例，调用方可以声明：

```java
@FeignClient(name = "user-service")
public interface UserClient {

    @GetMapping("/users/{id}")
    UserDTO getUser(@PathVariable("id") long id);
}
```

调用方写这个接口声明，由框架创建代理，不需要自己写一个 `implements UserClient` 的实现类。

业务代码调用：

```java
UserDTO user = userClient.getUser(123);
```

在服务发现、负载均衡等配套组件配置好以后，代理根据服务名选择节点，根据注解组织 HTTP 请求，再把响应解析成返回类型。[Spring Cloud OpenFeign 官方文档](https://docs.spring.io/spring-cloud-openfeign/reference/spring-cloud-openfeign.html)

我后来真正分清的是：**这个 Java 接口是客户端对 HTTP API 的包装，服务端识别的仍然是 HTTP 请求契约。**

服务端不会收到“调用 `UserClient.getUser`”这样的 Java 方法身份。客户端方法改名，HTTP 映射不变，发出的请求就可以不变。服务端也不需要使用 Java，更不需要知道 Feign 的存在。

Feign 本身是独立的 Java HTTP 客户端项目；Spring Cloud OpenFeign 是它与 Spring 体系的集成。不能把 Feign 本身当成整个微服务框架。[Feign 项目说明](https://github.com/OpenFeign/feign)

### 5.1 客户端可以替换，范式仍然成立

如果不想使用常规 Spring Cloud OpenFeign 的同步调用方式，可以选择其他客户端。Spring 的 HTTP Service Clients 可以通过接口代理组织调用，底层使用 WebClient 等工具；WebClient 也能接入 Spring Cloud 的负载均衡机制。[HTTP Service Clients](https://docs.spring.io/spring-framework/reference/integration/rest-clients.html#rest-http-interface)、[Spring Cloud 客户端集成](https://docs.spring.io/spring-cloud-commons/reference/spring-cloud-commons/common-abstractions.html)

Go 也有更完整的 HTTP 调用工具。例如 Kratos 可以生成带类型的 HTTP 客户端，并接入服务发现、节点选择、超时和中间件。并不是每种语言都得从基础 HTTP 客户端开始自行开发一遍框架。[Kratos HTTP 客户端](https://go-kratos.dev/docs/component/transport/http/)

这里真正需要团队完成的，是选型、装配和规范统一。声明或者生成的客户端，也需要接入合适的运行时组件；不能认为生成了代码，就自动拥有了所有治理能力。

### 5.2 HTTP/2、非阻塞和调用方便，是三回事

我一度觉得，既然常规 OpenFeign 是阻塞调用，那似乎就没什么意思了。这个判断太快。

同步调用有直接、容易理解的价值；异步或者响应式调用更适合某些并发和 I/O 组织需求。是否值得采用，要结合整个调用链来看。

常规 Spring Cloud OpenFeign 不会因为底层使用 HTTP/2，就自动变成非阻塞调用。上游 Feign 另有 `AsyncFeign`，也不能因此把两种集成方式混为一谈。[Feign 异步调用支持](https://github.com/OpenFeign/feign#async-execution-via-completablefuture)

WebFlux 通常配合非阻塞客户端使用。把阻塞调用直接放在事件循环线程上，会影响这些线程处理其他请求；需要合理安排执行线程，或者选择相配套的非阻塞调用方式。WebFlux 的主要预期收益是并发处理时的线程与资源使用，不保证单个请求一定更快。[Spring WebFlux 的性能与并发模型](https://docs.spring.io/spring-framework/reference/web/webflux/new-framework.html#webflux-performance)

**协议版本、线程模型、序列化方式和客户端编程方式，是几个可以分别选择、需要相互配合的维度。**

## 六、全 HTTP 的体系，真的只能是一个松散联盟吗

我曾经觉得，这套方式虽然能够跑，但没有主心骨。Java 用一套，Go 用一套，Python 又用一套，最后只能靠联调把大家凑在一起。

这个担心对应一种实际风险：如果各团队自行定义错误、时间、金额、超时、重试和追踪传递，最后确实可能形成一组行为不一致的服务。

但这是工程组织没有统一，不是 HTTP API 天生无法统一。

**主心骨可以是共同的契约、生成工具和运行规范，不一定必须是同一个品牌的框架。**

例如，可以统一用 OpenAPI 描述接口，通过生成器得到不同语言的客户端或服务端骨架，再为这些组件规定一致的错误、超时、身份与观测规则。OpenAPI 本来就支持工具根据契约生成多语言代码和测试；OpenAPI Generator 也提供多种语言与框架的生成器。[OpenAPI 规范](https://spec.openapis.org/oas/latest.html#introduction)、[生成器列表](https://openapi-generator.tech/docs/generators/)

Zalando 的实践就是一个例子：它围绕 HTTP/JSON 微服务建立 API First、统一接口规范、契约文件和评审机制。[Zalando 工程规范](https://opensource.zalando.com/restful-api-guidelines/)

因此，HTTP API 路线可以有两种很不一样的工程状态：

- 各团队分别组合工具，只对齐基本接口，公共调用行为比较分散。
- 围绕统一契约、生成客户端和公共治理机制组织，业务调用具有一致的使用方式。

这两种状态使用的都可以是普通 HTTP API。它们的差别在于组织和工具链的统一程度。

我也不能再用“这种方式好像没人用”去论证它的缺点。它有明确的企业实践，只是不会总被同一个框架名称归类；行业里到底占多少，不能凭自己的接触范围下结论。

### 6.1 公司想要统一的，是一套可以直接接入的服务开发范式

我后来追问大厂实践，其实想知道的并不只是“它们用哪个框架”。我更在意的是：一个团队开始开发产品，能不能直接使用公司已经规定好的框架、SDK、脚手架和公共组件，不必每次重新选型，再花时间对齐。

这个想法是成立的。公司可以统一接口怎样声明和发布、各语言使用什么调用组件、服务怎样发现、身份和错误怎样传递，以及怎样部署、观测和灰度。业务团队接入这套体系，公共机制由相应的平台团队长期维护。

**RPC 框架是落实这套范式的重要工具，公司提供的完整体系通常还包含框架周围的配套。** 例如调用框架读取注册中心里的地址和配置中心里的规则，在本地执行节点选择、超时和流量策略。框架与这些系统配合，才形成业务开发者能够直接使用的调用能力。

### 6.2 多框架共存，到底靠什么互通

我一开始觉得：无论各团队用什么，契约、通信协议、序列化方式总得统一吧？

这里需要说准范围。**一次具体调用的双方，必须具有兼容的接口约定和通信实现。整个公司可以同时存在几套协议，由共同支持的入口或适配机制连接起来。**

实际可以采用的做法包括：

- 框架不同，但约定同一种通信方式。例如各语言使用不同实现，跨服务调用共同遵守兼容的 gRPC 与 Protobuf 契约。
- 服务增加一个入口。例如已有 Thrift 接口继续服务原有调用方，再提供 HTTP API，让另一套系统能够接入。
- 由网关或其他适配组件转换。我们现在的 HTTP 到 Dubbo，就是在连接两套不同的接口表达。

同一注册中心可以帮助大家找到地址，但不会自动把 HTTP JSON 转成某个 RPC 方法的参数。**互通问题需要落实到双方能理解的报文，公共治理则可以跨不同的协议和框架统一。**

### 6.3 公开案例给我的参照

下面记录的是公开资料对应时期的实践，用于理解组织方式，不代表这些公司在 2026 年只有一种技术栈，也不能据此计算市场占比。

| 公司与资料时间 | 可以确认的组织方式与认识 |
| --- | --- |
| 阿里：2021 年文章及 Dubbo 官方落地说明 | 内部长期发展 HSF，后来与开源 Dubbo 融合为 Dubbo 3。2020 年已有双十一试点，2021 年正式发布 3.0.0，官方披露 2022 年双十一后已广泛落地。不能简单理解成全集团从 Dubbo 1 一路升级到 3。[融合背景](https://www.alibabacloud.com/blog/dubbo-3-0-service-discovery-with-support-for-millions-of-clusters-and-scalable-microservice-architecture_597851)、[发布档案](https://archive.apache.org/dist/dubbo/3.0.0/)、[落地说明](https://dubbo.apache.org/en/overview/what/) |
| 字节：2022—2023 年分享及 Kitex 文档 | 使用 IDL 和生成代码，HTTP 与多种 RPC 协议并存，服务语言也不止 Go。Kitex 提供通信与治理扩展，接入公司配套体系。[内部体系分享](https://www.cloudwego.io/zh/cooperation/interface_testing/)、[Kitex 概览](https://www.cloudwego.io/zh/docs/kitex/overview/) |
| 腾讯：北极星与 tRPC 官方文档 | 存在多套服务框架，北极星整合服务发现与治理，tRPC 提供多语言调用框架。统一治理可以在保留多种框架的情况下推进。[北极星背景](https://polarismesh.cn/docs/北极星是什么/简介/)、[tRPC 开源说明](https://trpc.group/zh/blog/notice/) |
| 美团：2019 年整体架构与 Mesh 演进文章 | OCTO 组织通信框架、命名服务、配置、监控和管理平台；后续公开了把更多治理能力放进代理与控制面的演进方案。这是历史路线的记录。[OCTO 架构](https://tech.meituan.com/2019/08/08/large-scale-microservice-communication-framework.html)、[Mesh 演进](https://tech.meituan.com/2019/12/12/octo.html) |
| Google：2023 年论文，主要观察数据来自 2020—2022 年 | 研究涉及的自有产品及支撑系统，绝大多数使用内部 Stubby RPC 栈。不能从 Google 开源 gRPC，就推断内部全部使用开源 gRPC。[RPC 实证研究](https://homes.cs.washington.edu/~arvind/papers/google-rpc.pdf) |
| Meta：2023 年 ServiceRouter 架构 | Thrift 是主要 RPC 体系，ServiceRouter 作为嵌入服务的路由库，组织发现、负载均衡、安全和观测。服务网格也可以主要通过进程内库实现。[ServiceRouter 架构](https://atscaleconference.com/servicerouter-hyperscale-service-mesh-at-meta/) |
| Uber：2022 年服务网格与 2026 年后端接入文章 | HTTP、gRPC、TChannel 共存，配合 IDL 注册和统一服务网格。已有多种协议可以接入共同的发现、路由与治理机制。[服务网格](https://www.uber.com/us/en/blog/better-load-balancing-real-time-dynamic-subsetting/)、[2026 年接入说明](https://www.uber.com/us/en/blog/designing-mcp-gateway/) |
| Netflix：2023 年文章与 2026 年分享 | 从 Eureka、Ribbon 演进到混合 REST、GraphQL、gRPC，并把部分治理放进 Envoy。2026 年工程师称 gRPC 已是主要服务间框架；不能一直拿早年的 HTTP 体系代表现状。[2023 年演进](https://netflixtechblog.com/zero-configuration-service-mesh-with-on-demand-cluster-discovery-ac6483b52a51)、[2026 年分享](https://events.linuxfoundation.org/grpconf/program/schedule/?id=1283297) |

阿里还有个很能说明问题的细节：迁移到 Dubbo 3 时，可以通过扩展 HSF 协议继续兼容原有系统。**统一到一个框架，与把全部调用改成同一种协议，是可以分阶段完成的两项工作。**[HSF 协议扩展说明](https://dubbo.apache.org/en/overview/what/overview/)

这些案例支持大型互联网系统长期采用服务化的判断，但服务粒度仍然要单独看。Google 上面的论文就明确把研究对象中的很多系统称为 SOA：它们没有拆到最小功能单元。大规模服务化与反对过度拆分可以同时成立。

## 七、既然 HTTP API 也能这样做，RPC 框架还贡献了什么

### 7.1 框架把一部分调用机制组织成相对统一的体系

这也是我中途产生的一个很自然的疑问：既然调用体验可以包装好，治理能力也能接进来，RPC 框架的必要性在哪里？

后来我觉得，RPC 框架很重要的一项贡献，正是**把原本需要组合、约定和维护的一部分调用机制，组织成相对统一的契约和实现体系。**

通常双方会围绕框架支持的服务定义、消息类型和调用语义协作。客户端生成或代理、服务端分发、编解码和错误表达等机制，能够在这套体系里配合起来。

不同框架的范围仍然不同。Dubbo 集成了服务发现、负载均衡、版本与分组、路由等能力；gRPC 的统一重点包括服务定义、消息、调用接口、状态、截止时间和流式通信，完整服务治理还要看语言实现与配套环境。[gRPC 核心概念](https://grpc.io/docs/what-is-grpc/core-concepts/)、[Dubbo 服务治理](https://dubbo.apache.org/en/overview/what/core-features/traffic/)

**统一接入一套 RPC 框架，可以减少团队自行组织这些机制的工作，但不代表接入后所有跨语言行为就天然完全一致。** 各语言 SDK 的能力、版本和数据映射，仍然需要确认。

RPC 框架也经常提供高效的编码、连接复用和通信机制。这些是实际价值，但不能把框架存在的全部意义缩成“报文小一点”。

我现在能接受的认识是：HTTP API 配套体系和 RPC 框架都能把调用包装得很好。要比较的是各自已经组织好了什么、还需要团队补什么，以及这些能力是不是当前项目真正需要的。

### 7.2 我们共享的 Java API 包，本身就是契约

这次我进一步意识到，我们一直在使用契约，只是我以前没有把它单独拎出来理解。

每个服务提供自己的 API 包，里面有开放的接口、方法和出入参类型。例如 User 服务的实际声明是：

```java
UserResponseDTO queryUserById(Long userId) throws AppException;
```

接口和 `UserResponseDTO` 的字段一起，说明调用什么、传什么、返回什么。调用方引入 API JAR 后，编译器就能检查方法和类型，IDE 也能提供提示。[User RPC 接口](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-api/src/main/java/com/github/chenzm77/user/api/v1_0_0/IUserService.java:11)

**这是一种用 Java 类型系统声明、再通过 JAR 分发契约的方式。** 它并非 Dubbo 独占，经典 Dubbo Java 开发采用它尤其自然。调用方只需要接口与模型，不需要把提供方的业务实现引进来。

但光有接口，还不会自己发起网络调用。我们通过 `@DubboReference` 注入的，是 Dubbo 在调用方创建的代理。调用方法时，代理收集接口、方法、参数类型和参数值等信息，再交给框架完成寻址、编码和发送。服务端解码参数，找到业务实现并执行。[项目中的引用方式](/Users/zhemengchen/group-buy-market/group-buy-market-auth/group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/acl/UserServiceProfileProvider.java:18)

三件事要分清：

| 部分 | 在这里做什么 |
| --- | --- |
| Java API 包 | 声明接口与类型，供调用双方编译、理解和使用 |
| Dubbo 代理及运行库 | 把方法调用落实成远程调用 |
| Hessian2 编解码库 | 把要传输的值编码成字节，再还原为本地值 |

网络上传的是调用信息和数据，不是每次把 API JAR 发送给对方。编译检查也只针对调用方本地依赖的 API 版本；远端部署了不兼容版本，仍然可能运行失败。

### 7.3 没有共享 API 包，也没有共享 IDL，双方怎么对齐

这是我这轮最卡的一点：Go 不能直接使用 Java API 包，那 Dubbo 加 Hessian2 到底靠什么跨语言？

**可以由开发者照着 Java 契约，在 Go 侧手工写出对应声明。约定仍然存在，只是没有通过同一份中立文件自动生成两端代码。**

调用方需要对齐目标 Java 接口、方法和参数类型；如果想接收类型化对象，还要建立 Java 类与 Go 结构体之间的映射。字段名、数值类型、集合和异常等，也要符合相应编解码实现的规则。

```text
Java 接口和 DTO 是契约来源
    ↓ 开发者读取、对照
Go 的调用声明、结构体与类型映射
    ↓ 框架和编解码库执行
Dubbo 协议 + Hessian2 通信
```

已有 Java 服务通常可以保持原样，由新增 Go 调用方完成适配。前提是双方框架与编解码库能够支持这些接口用到的类型，不能把“可以跨语言”理解成任意 Java 对象特性都能无成本搬过去。[Dubbo-go Hessian2 类型映射](https://github.com/apache/dubbo-go-hessian2)

Hessian2 能在对象编码中携带类型名和字段定义，并在后续通过引用复用这些定义。接收方不必拿到 Java 类的字节码，也能读取数据；有本地类型映射时，就能进一步还原为对应结构体。这里的“自描述”只帮助解释数据，不会自动告诉开发者该调用哪个业务方法、金额以什么为单位。

传统手工对齐的麻烦主要在这里：Java 契约变了，另一语言的手写声明也可能需要修改；空值、枚举、数值和复杂类型的语义还得逐项对齐。实际网络调用和二进制编解码仍由框架完成，不需要业务代码自己实现协议。

我设想的“写一个中立契约文件，再生成客户端”也可以用于这条通信路线，但需要相应工具支持。Kitex 的 Dubbo 扩展就可以借助 Thrift IDL 生成 Go 代码，再通过 DubboCodec 使用 Dubbo 加 Hessian2 通信，并声明对应 Java 类名。[Kitex Hessian2 支持](https://www.cloudwego.io/docs/kitex/tutorials/basic-feature/protocol/serialization-protocol/hessian2/)

**契约文件用 `.thrift`，线上数据仍然可以用 Hessian2。IDL 描述接口和结构，生成器决定怎样落成代码，编解码器决定怎样表示线上数据；这几个角色不能混在一起。**

### 7.4 `.proto` 怎样变成客户端和服务端代码

使用 Protobuf IDL 时，契约最初写成与 Java 无关的文件。例如下面是理解用的查询用户接口，并非项目已经采用的声明：

```protobuf
syntax = "proto3";
package user.v1;
option java_multiple_files = true;
option java_package = "example.user.v1";

service UserService {
  rpc QueryUserById(UserQuery) returns (UserReply);
}

message UserQuery {
  int64 id = 1;
}

message UserReply {
  int64 id = 1;
  string nickname = 2;
}
```

这里声明了服务、方法、请求消息和响应消息。字段后面的数字是线上字段标识，需要按兼容规则维护；不是排版时随便编的序号。

生成工具根据这份声明输出不同语言的代码：

| 生成什么 | 有什么用 |
| --- | --- |
| 消息类型和编解码代码 | Java 得到消息类，Go 得到相应结构体；提供数据构造和 Protobuf 编解码能力 |
| 客户端调用代码 | 提供带明确参数和返回类型的方法，将调用交给框架运行库 |
| 服务端接口或基类及分发代码 | 把请求接到开发者需要实现的业务方法上 |

在 gRPC 的工具链里，Protobuf 生成器主要生成消息相关代码，gRPC 插件再生成 RPC 相关代码。服务端实现生成的接口或基类，业务逻辑仍然由人编写。[gRPC Java 基础教程](https://grpc.io/docs/languages/java/basics/)

Java 调用方例如可以这样使用生成的代码：

```java
UserServiceGrpc.UserServiceBlockingStub client =
        UserServiceGrpc.newBlockingStub(channel);

UserReply user = client.queryUserById(
        UserQuery.newBuilder().setId(123L).build()
);
```

这里的 stub 就是客户端桩：知道具体远程方法与消息类型，再通过提供给它的 channel 和框架运行库执行调用。Go 调用方可以从同一份 `.proto` 生成自己的客户端；两边共享的是通信约定，使用的是各自语言的类型。[gRPC 生成代码说明](https://grpc.io/docs/languages/java/generated-code/)

**因此，IDL 方式也有强类型和编译检查。** 主要区别在于，我们目前直接共享手写的 Java 接口与 DTO；这条路线则从中立声明生成各语言代码。生成的 Java 代码同样可以打成 JAR，此时 JAR 是契约的 Java 产物，原始声明在 `.proto` 里。

Dubbo Triple 的 Protobuf IDL 模式也采用这套思路，使用 Dubbo 的生成工具产生对应代码，再接入 Dubbo 运行库。它与 Triple 的 Java 接口模式要区分，开启 Triple 不会自动替现有 Java API 包生成一份 `.proto`。[Triple IDL 开发说明](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/protocols/triple/idl/)

### 7.5 OpenAPI 怎样变成 HTTP 客户端

HTTP API 的中立契约可以用 OpenAPI 的 YAML 或 JSON 文档声明。它描述 HTTP 方法与路径、参数在路径还是查询或请求体中、对象字段、响应状态与格式，以及相应的安全要求。`operationId` 可以给操作一个明确名称，供生成工具组织客户端方法。[OpenAPI 操作定义](https://spec.openapis.org/oas/v3.1.html#operation-object)

调用方选择生成器支持的语言和客户端实现，例如 Java 的 Feign 或 WebClient，得到模型和 API 调用代码。方法内部根据声明组织路径、参数、请求体和响应解码；业务代码可以使用带类型的方法调用，不必在每个调用点手写 HTTP 请求。[OpenAPI Generator Java 客户端](https://openapi-generator.tech/docs/generators/java/)

服务端也可以从同一份文档生成 Spring 接口、模型和服务端骨架，再实现业务。也可以先写符合约定的 HTTP 入口，从代码导出文档；需要明确最终以哪份内容为准，避免实现与文档各改各的。[OpenAPI Generator Spring 支持](https://openapi-generator.tech/docs/generators/spring/)

这让我把几种形式真正对照起来了：

| 方式 | 最初维护什么 | 调用方怎样获得入口 |
| --- | --- | --- |
| 共享 Java API 包 | Java 接口和 DTO | 引入 JAR，框架创建类型化代理 |
| 跨语言手工适配 | 提供方接口约定与本地映射 | 手写本语言的模型、调用声明和适配 |
| Protobuf IDL 模式 | `.proto` | 生成本语言的消息与 RPC 调用代码 |
| OpenAPI 模式 | OpenAPI 文档 | 生成本语言的模型与 HTTP 客户端 |
| 泛化调用 | 接口、方法、类型等调用描述 | 通过通用入口，在运行时解释描述并组织调用 |

**契约声明、生成代码、框架运行库，是三个配合的部分。** 生成器也不会自动安排好公司的服务发现、负载均衡和认证，客户端仍然需要相应的运行时配置与集成。各工具对契约语法、语言和框架的支持范围也需要核对。

这些声明主要约束接口和数据结构。用户是否存在、金额的单位、重试是否可能重复扣款等语义，还需要明确的文档、实现和验证；有编译检查也不意味着所有契约问题都消失了。

### 7.6 我们项目里的 AppException，正是一个跨语言类型映射实例

讨论到这里，我才把前面读过的两段代码接上：Java 服务的公共 `AppException` 和 Go 网关的 `apperror.AppException`，其实就是双方分别声明同一个异常契约。

Java 异常中有 `code`、`info`、`category`；Go 结构体有对应字段，并通过 `hessian` 标签声明字段名。`ErrorCategory` 在这里也按 Java 枚举对象的表示接收，其分类名称放进 Go 结构体的 `Name` 字段。[Java 异常](/Users/zhemengchen/group-buy-market/group-buy-market-common/src/main/java/com/github/chenzm77/common/exception/AppException.java:9)、[Go 异常与字段映射](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/apperror/error.go:6)

项目在 `rpc` 包的 `init()` 中注册：

```go
hessian.RegisterPOJOMapping(
    "com.github.chenzm77.common.enums.ErrorCategory",
    &apperror.ErrorCategory{},
)
hessian.RegisterPOJOMapping(
    "com.github.chenzm77.common.exception.AppException",
    &apperror.AppException{},
)
```

**这是 Go 进程内 Hessian2 编解码库的类型注册。** 它维护 Java 类型名到 Go 类型信息的对应关系，解码器直接读取这份表，Dubbo-go 通过调用解码器间接使用它。这里没有发布一个远程接口，也没有向 Nacos 注册服务。[项目注册入口](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/rpc/errors.go:8)、[Hessian2 注册实现](https://github.com/apache/dubbo-go-hessian2/blob/v1.12.5/pojo.go#L135)

传进去的空结构体指针用于提供类型信息，解码器会根据类型创建本次响应所需的对象，不是让所有响应共用这个空对象。

```mermaid
flowchart TD
    J["Java Dubbo 将异常编码进响应"] --> D["Go Dubbo 解析响应结构，调用 Hessian2 解码器"]
    D --> H["Hessian2 根据类型名、字段和注册映射还原对象"]
    H --> A["AppException 对象，包含嵌套的 ErrorCategory"]
    A --> E["Dubbo-go 按异常结果处理，作为 Go error 返回"]
    E --> W["网关读取业务字段，组织 HTTP 失败响应"]
```

这里两套机制各管一部分：Dubbo-go 理解 Dubbo 报文、请求与响应的对应关系，以及返回值还是异常等结果语义；Hessian2 库负责把数据字节还原为本地值。响应中的异常对象最终能成为 `*apperror.AppException`，来自我们注册的类型映射。

还原成结构体之后，还要让它能沿 Go 的错误返回通道继续传递。我们的 `*AppException` 实现了 `Error() string`，因此满足 Go 的 `error` 接口。当前 Dubbo-go 的异常分支能通过 `expt.(error)` 取得并保留这个对象及其业务字段。[Go error 实现](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/apperror/error.go:18)、[当前 SDK 的异常分支](https://github.com/apache/dubbo-go/blob/v3.3.2/protocol/dubbo/impl/hessian.go#L306)

当前 SDK 还会优先把 Hessian 的 `Throwabler` 类型转成 `GenericException`。我们的结构体没有嵌入 Hessian `Throwable`，只实现 Go `error`，就是为了保留上述业务字段；具体兼容原因也写在注册处注释里。

**类型注册解决“字节怎样还原成我的结构体”，`Error()` 解决“这个结构体怎样作为 Go error 返回”。** 业务字段还在对象中，`Error()` 返回消息并不意味着整个对象被转成了一个字符串。

普通业务 DTO 则主要走泛化调用和通用 Map 表示，网关没有为每个 DTO 注册结构体。路由里的 `interfaceName`、`methodName`、`parameterTypes` 提供调用描述，不包含完整 DTO 字段 Schema，也不会为每个业务接口生成一个专用 Go 客户端。[路由模型](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/route/model.go:43)、[实际泛化调用](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/rpc/client.go:97)

## 八、我对 gRPC 的误解，为什么会影响整套判断

### 8.1 基于 HTTP/2，不等于直接提供普通 HTTP API

我原本以为，gRPC 基于 HTTP/2，就应该能够直接理解前端请求，像 Spring MVC 一样根据外部 URL 找到接口，并把 JSON 参数交给业务代码。

这个理解把底层通信协议和完整的应用接口契约混在一起了。

典型的 gRPC 请求会通过类似下面的路径表达服务和方法：

```http
POST /example.UserService/GetUser
Content-Type: application/grpc
```

请求体还需要符合 gRPC 的消息封装与编码规则，响应也有对应的状态表达。普通前端的 `GET /users/123` 或者任意 JSON POST，并不会因为同样使用 HTTP，就自动成为这个 gRPC 调用。[gRPC HTTP/2 协议规范](https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-HTTP2.md)

我后来强调的那句话其实很准确：

> gRPC 那个 URL，说白了就是服务名和方法名的一种表达。

它确实能够让 gRPC 服务端找到处理方法。但这个路径和我们对外设计的业务 URL 之间，需要另有约定；gRPC 不会凭空知道 `/users/123` 应该如何映射到 `GetUser`。

### 8.2 使用 HTTP 和面向服务方法，并不冲突

gRPC 直接证明了这一点：它可以基于 HTTP/2，同时仍然采用服务方法和消息契约。

因此，不能再把 RPC 理解成“必然不用 HTTP 的私有协议”，也不能说 HTTP 和 RPC 本身互相排斥。我们实际比较的，是普通 HTTP API 与某种具体 RPC 契约之间的差异。

同样，RPC 服务也不天然只能在一个封闭内网里使用。外部客户端只要遵守契约和协议，也能够调用。需要适配的原因，是调用双方原本使用的接口契约不同。

还有一处历史认识需要保留为纠正：我曾试图从“最开始只有 HTTP，后来出现 RPC 框架”来推演。这个顺序不准确。Sun RPC 在 1988 年就已有公开规范，远早于微服务概念流行；HTTP API 则是微服务发展中的一条重要通信路线。[Sun RPC 规范](https://www.rfc-editor.org/rfc/rfc1050.html)、[2014 年的微服务介绍](https://martinfowler.com/articles/microservices.html)

### 8.3 gRPC 和 Dubbo 接近，并不意味着能力范围完全相同

两者都可以围绕服务方法完成远程调用，但选择它们时还要看契约形式、语言 SDK、治理生态和具体协议。

gRPC 常用 `.proto` 定义服务与消息，再生成多语言代码。Dubbo 既有围绕 Java 接口协作的模式，也有基于 IDL 的方式，具体行为还要结合所选协议。

我们的项目当前使用的是 **dubbo 协议 + Hessian2**。不能把我们这条调用链的类型适配成本，直接套到所有 gRPC 或 Triple 方案上。

即使某些模式使用同样的 HTTP/2 和 Protobuf，也不意味着两个框架的开发模型、治理能力和生态就完全相同。特别是 Triple 的 Java 对象模式还可能把其他编码封装在消息内部，不能因为“都基于 HTTP/2”就认为任意 Java 对象契约可以直接与原生 gRPC 业务契约互通。[Triple Java 接口模式说明](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/protocols/triple/interface/)

动态调用也要看具体机制。Dubbo 泛化调用可以按接口、方法和参数类型发起请求；gRPC 的动态调用工具仍然需要消息描述，可以来自本地契约文件，或者已开启的服务反射。它不会自动把任意 JSON 理解成正确的 RPC 参数。[gRPC 反射机制](https://grpc.io/docs/guides/reflection/)

## 九、回到网关：究竟哪些复杂度来自协议适配

API 是 Application Programming Interface，应用程序编程接口。API 网关就是访问后端 API 的入口，它可以在入口执行公共处理，也可以进行接口适配。HTTP 转 HTTP，同样可以构成 API 网关；是否转换成其他协议，不是这个名称成立的条件。

### 9.1 我们采用的是 RPC 入口加 HTTP 网关适配

按当前项目对网关开放的业务调用链来看，我们的结构是：

```mermaid
flowchart LR
    E["外部 HTTP 请求"] --> G["Go 网关：HTTP 处理与契约适配"]
    G --> D["Dubbo-go 泛化调用"]
    D --> P["Java 服务的 Dubbo 入口"]
    P --> B["Application / Domain 业务逻辑"]
    A["其他内部服务"] -->|"Dubbo RPC"| P
```

这里说的“RPC 路线”，是描述业务调用的组织方式，不是说项目里的进程只能存在 RPC 端口，连健康检查、管理端点都不能有。

外部 HTTP 请求不能直接作为 Dubbo 请求发给后端。网关需要按照路由契约，把 HTTP 表达转换成 Dubbo 调用所需的信息。

我们目前的普通参数路径大致是：

```text
GET 查询参数，或者 JSON 请求体
    ↓
网关解析成 Map / 列表等通用容器
    ↓
结合接口名、方法名、参数类型，组织泛化调用参数
    ↓
Dubbo-go 按 Hessian2 编码并完成网络调用
    ↓
Java 侧还原参数并执行业务
```

返回时也要把解码后的对象、Map 和列表规整成我们希望对外提供的 JSON。

这里不是我们手写整套 Hessian2 编码器。我们的工作是把参数准备成 SDK 能接受的表示，实际协议编码和网络通信由 SDK 完成。当前实现可以在[参数解析](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/httpapi/plugin_adapter_single_dto.go)和[RPC SDK 装配](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/rpc/sdk.go)中对应起来。

### 9.2 路由配置多几个字段，不是决定性差别

我对前面解释提出过一个反驳：

> HTTP API 也得有路由配置。只要有这个机制，表达目标服务，还是再加接口名和方法名，并没有本质区别。

这个反驳成立。

把路由表从“路径对应服务名”扩展为“路径对应服务、接口、方法和参数类型”，可能只是固定机制中的一些字段，并不必然产生很大的开发负担。

**真正有分量的区别，是网关是否需要理解并重组业务报文。**

如果后端直接提供与外部契约一致的 HTTP API，网关就可以转发查询参数和请求体，交给后端 HTTP 入口绑定。它可以不理解某个业务 DTO 的结构，也不需要为了发起 RPC 再解析、规整、编码一次业务参数。

当然，如果对外和对内的接口还需要聚合、裁剪字段或改变参数语义，哪怕双方都是 HTTP，也仍然需要适配。能否直通，取决于契约是否一致。

### 9.3 一个 DTO 是我们选择的约束，不是 Dubbo 的限制

我们当前普通 HTTP 入口约定零参数或者单 DTO，GET 使用平铺查询字段，复杂结构使用 JSON 请求体。

这样可以让网关保持通用，不必为每个多参数方法再维护一套参数绑定规则。

**这是一项用接口约束控制适配成本的项目决定，不是说 Dubbo 不能接收多个参数。** 只在内部使用的 RPC 接口，也不必被解释成必须遵守这套公网 HTTP 参数规则。

### 9.4 纯 HTTP 能省掉一部分异常转换，但不会消灭网关自己的失败

我当时还想到：后端既然直接处理 HTTP，就可以在服务端把异常转成统一的 HTTP 状态和响应 JSON，前端直接处理，网关不用再认识 Java 的异常对象。

这项收益确实存在。后端如果已经返回约定好的结果或者错误响应，网关可以直接转发。`Result<T>` 可以是团队选择的一种响应契约，但并不是 HTTP API 必须采用的形式。

但我之前梳理网关时已经遇到过另一个事实：有些失败发生在调用后端之前，或者根本没有得到后端响应。

例如身份校验失败、业务限流、找不到目标、连接失败和超时。这些仍然需要由网关处理。

因此，我们的 `requestFailure` 不只是承接后端 `AppException`，还表达网关自己的失败。更换为全 HTTP 后端，可能缩小它的转换职责，但不会自动让所有网关失败处理消失。当前分类在[网关错误处理](/Users/zhemengchen/group-buy-market/group-buy-market-gateway/internal/httpapi/errors.go)中有具体体现。

### 9.5 网关仍然需要做多少事，取决于我们给它什么职责

鉴权、限流、灰度、观测，以及登录 Cookie、刷新凭证、支付回调这些特殊处理，并不因为后端改为 HTTP 就全部消失。

服务拥有 HTTP API，也不代表所有内部接口都应该原样提供给外部。对外开放哪些能力、接受哪些身份和参数，仍然是接口边界的设计问题。

我之前设计 behavior，也是为了把这些少数接口的特殊动作放进明确的扩展点：主流程负责串联，特殊接口提供自己的参数、成功响应、失败响应等处理方案。

**全 HTTP 可能让网关的普通转发更简单，但不会替我们取消产品和业务入口本来就需要的能力。**

这也解释了为什么我既能承认协议适配是额外成本，又仍然认为当前网关的工作量可以接受。它是一个明确的取舍，不需要夸大，也不必否认。

## 十、性能到底应该怎么比较

### 10.1 JSON 的成本是真实的，但不是 HTTP 的宿命

JSON 要携带字段名，很多数据采用文本表达。对于常见结构化业务数据，Protobuf 等编码通常能提供更紧凑的数据和更高效的解析。[Protobuf 官方介绍](https://protobuf.dev/overview/)

调用量很高、数据量很大、服务间转发次数很多时，这些成本值得认真考虑。

但 HTTP body 不必只能是 JSON。双方也可以约定二进制数据格式，再通过 HTTP 传输。换格式后，契约、编解码和工具链需要相应配好，不能只改一个请求头。

因此，要分别比较：

| 维度 | 典型选择 |
| --- | --- |
| 接口表达 | HTTP API、RPC 服务方法 |
| 通信协议 | HTTP/1.1、HTTP/2、dubbo 协议等 |
| 数据编码 | JSON、Protobuf、Hessian2 等 |
| 调用方式 | 同步、异步、响应式 |
| 执行模型 | 工作线程、事件循环等 |
| 治理机制 | 超时、负载均衡、故障处理、追踪等 |

这些维度有关联，但不能凭一个产品名直接替代全部分析。

### 10.2 RPC 的性能价值，不能靠错误的前提解释

我之前讨论 Dubbo 时，会想到连接复用、请求标识、紧凑报文和适合 Java 对象的编码。这些都可以是某个具体实现的优势。

但 HTTP/1.1 也可以通过多个连接并发调用，不能说使用 HTTP 就没有并发能力。HTTP/2 还提供同一连接上的多路并发和头部压缩，普通 HTTP API 也能利用这些机制。[HTTP/2 标准](https://www.rfc-editor.org/rfc/rfc9113.html)

编码协议中的类型或引用复用，也不能未经核对就说成跨整条连接长期存在的字符串缓存。

**具体优化点要落在具体协议和具体实现上，不应该给“HTTP”和“RPC”分别贴一个慢和快的标签。**

Triple 相比 dubbo 协议的价值，也不能简单理解成“HTTP/2 一定比原协议更快”。Dubbo 官方同时把二者列为高性能协议，强调 Triple 在网关、多语言、gRPC 兼容和 Streaming 方面的综合能力。原有 dubbo 协议在适合的内部调用场景中仍然可以很高效。[Dubbo 协议选型说明](https://dubbo.apache.org/en/overview/mannual/java-sdk/reference-manual/protocol/overview/)

具体表现还要看编码模型和实现。例如 Triple 的 Java 对象模式可能在消息内再包装 Hessian2 等编码，不能把它与直接使用 Protobuf 的模式当成完全相同的成本。[Triple Java 接口模式的编码说明](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/protocols/triple/interface/)

### 10.3 数据库经常重要，不代表通信成本没有价值

“单次请求主要耗时在数据库”可能符合某个接口的实际情况，但不能据此认为序列化、连接和报文处理永远不值得优化。

反过来，也不能因为某种编码更高效，就宣称整个业务请求一定获得明显提升。

要看目标指标是单次延迟、吞吐、CPU、内存还是带宽，再看通信在总成本里占多少。某些核心链路值得压缩每次调用的成本，另一些系统则更在意接入和维护的便利。

我们网关的参数解析、对象转换和编码同样有成本。**“我接受这个成本”是一项架构选择；“它没有性能代价”则需要测量，不能凭感觉下结论。**

## 十一、我真正想要的结合：统一调用体系，同时拥有 HTTP API

讨论到这里，我进一步澄清了自己想要的东西：**异构服务通过同一套调用框架的各语言实现，完成注册、发现和调用；与此同时，这套框架还能让业务服务直接提供普通 HTTP API。**

我在意的是整个服务调用体系能够由一套机制组织起来。全程使用普通 HTTP，不是这个目标的必要条件。

### 11.1 一种可行方案：全程 HTTP API，统一契约和配套工具

服务对外、服务之间，都通过普通 HTTP API 调用；异构服务在统一契约和配套机制下协作。这仍然是一套完整可行的组织方式。

```mermaid
flowchart LR
    E["外部客户端"] --> G["HTTP 网关"]
    G --> H["User 的 HTTP Server"]
    A["Order 的统一 HTTP 客户端"] --> H
    H --> B["同一份用户业务逻辑"]
```

服务端只需要 HTTP 入口。内部调用者可以使用生成的客户端或者代理方法，调用工具再完成参数绑定、节点选择、请求编码和响应解码。

这里的“统一”不要求所有语言都使用同一个 HTTP 框架，但要在契约和公共行为上形成共同约束。不同语言工具可以各有实现，只要团队能够保证它们符合这些约定。

**它同时拥有普通 HTTP API 的接入方式，以及组织良好的内部调用体验。** 如果继续使用 JSON，也继续承担 JSON 的成本。

不过，统一契约文档和代码生成，只解决了其中一部分统一问题。运行时的注册、发现、节点选择和调用规则，还要由配套组件组织好。它不是我心里“同一套框架把异构服务调用都承接起来”的唯一实现，也不应该被写成我最终理想方案的准确描述。

### 11.2 更接近我目标的方案：统一框架，对外 HTTP、对内 RPC

异构服务通过同一套框架的不同语言 SDK 完成内部调用，服务端又能把业务能力同时提供为普通 HTTP API。两种入口共享业务实现，也尽可能复用框架里的调用处理能力。

需要对外提供 HTTP API 的业务服务，在同一个进程里提供 HTTP 和 gRPC 两种入口。它们完成各自的协议处理，然后进入同一份业务实现。

```mermaid
flowchart LR
    E["外部 HTTP 请求"] --> W["网关：HTTP 转发"]
    W --> H
    A["其他内部服务的 gRPC 客户端"] --> R
    subgraph U["User 服务：同一个进程"]
        H["HTTP Server：例如 8080"] --> B["同一个 UserApplicationService"]
        R["gRPC Server：例如 9090"] --> B
    end
```

我追问过：“这是不是意味着某些服务要实现两个 Server？”

**按图里这种部署形式，是的。两个 Server 分别处理两种入口，但业务服务仍然可以是一个进程，业务逻辑也只写一份。**

用我熟悉的 Java 分层理解，就是 trigger 层有 HTTP Controller 和 RPC Provider，它们都调用同一个 Application Service。只在内部使用的服务，可以只提供 RPC 入口。

同一份契约还可以生成两种入口的绑定代码。比如用下面的方法定义表达 HTTP 映射；这里只展示方法部分：

```protobuf
rpc GetUser(GetUserRequest) returns (User) {
  option (google.api.http) = {
    get: "/users/{id}"
  };
}
```

HTTP 请求到服务后，可以由生成的 HTTP Handler 直接绑定到请求对象，再调用业务实现。它不必再经过一次 gRPC 网络转发。Kratos 就提供这种 HTTP 绑定机制，并支持在一个应用中装配 HTTP 和 gRPC Server。[HTTP 绑定机制](https://go-kratos.dev/docs/component/transport/http/)、[应用中的多 Server 装配](https://go-kratos.dev/docs/component/registry/)

但两个 Server 并不是这个架构的必然要求。**双入口说的是能够接收两种调用契约；具体可以由两个 Server 实现，也可以由框架在同一套服务端协议栈中支持。**

### 11.3 Triple 为什么很接近我真正想要的东西

Dubbo 的 Triple 演进正好说明，统一 RPC 体系和普通 HTTP API 可以放在同一套框架里。

Java 业务服务可以继续处于 Dubbo 的服务发现、调用和治理体系中，同时通过 Triple REST 为业务方法声明普通 HTTP 路径、参数绑定与响应方式。内部调用者继续使用 Dubbo SDK，外部调用者使用约定好的 HTTP API。

```mermaid
flowchart LR
    E["外部 HTTP 请求"] --> W["网关：HTTP 转发"]
    W --> T
    A["内部服务：Dubbo 各语言 SDK"] -->|"兼容的 Triple 调用"| T
    subgraph U["业务服务进程"]
        T["Dubbo Triple 服务端协议栈"] --> B["同一份业务实现"]
    end
```

Java 的 Triple REST 文档明确说明，它复用已有 Triple HTTP 协议栈，不需要为 REST 访问额外开放端口。因此，不必一定再建一套独立的 Spring MVC Server，才能获得普通 HTTP 入口。[Triple REST 使用手册](https://dubbo.apache.org/en/overview/mannual/java-sdk/reference-manual/protocol/tripe-rest-manual/)

这里仍然需要区分：HTTP 传输提供基础，HTTP API 的路径映射、参数绑定和响应编码则是框架明确实现的能力。不是任意基于 HTTP/2 的 RPC 实现，都自然拥有这些功能。

**我认为 Triple 的重要意义之一，就是在保留 Dubbo 调用与治理体系的同时，提高多语言、HTTP API、网关以及 gRPC 生态的互通能力。** Dubbo 的设计目标文档确实明确讨论了浏览器和 HTTP API 接入，以及协议实现与服务治理的整合。[Triple 的设计目标](https://dubbo.apache.org/en/overview/reference/protocols/triple/)

当双方使用兼容的 Protobuf 服务与消息契约时，Triple 服务和原生 gRPC 客户端、Triple 客户端和原生 gRPC 服务可以互调。协议互通仍然要与服务发现分开看：原生 gRPC 不会因此自动读取 Dubbo 在 Nacos 中的注册信息、版本和路由规则，需要另行接入相应发现与治理机制。[Triple 与 gRPC 互调示例](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/protocols/triple/grpc/)、[gRPC 名称解析](https://grpc.io/docs/guides/custom-name-resolution/)

这并不等于 Triple 在任何场景都比 dubbo 协议更快。它增加的是适用范围和组织方式的选择，具体性能仍然要结合序列化模式、SDK 实现和工作负载判断。

同一套框架也不代表所有语言 SDK 的扩展能力和版本支持完全一样。Java 的 REST 注解能力、各语言间的类型与错误映射，仍然要按实际版本核对。gRPC 的各语言实现统一了 RPC 契约与调用模型，注册发现和完整服务治理还要另看集成环境，不能与 Dubbo 的能力范围直接画等号。

### 11.4 自动转码代理，是另一种部署方式

还可以让业务服务只提供 gRPC，由 gRPC-Gateway 或 Envoy 根据契约，把外部 HTTP/JSON 转成真正的 gRPC 调用。

这时路径是：

```text
外部 HTTP/JSON
    ↓
转码代理：依据映射转换参数和响应
    ↓
gRPC 网络请求
    ↓
业务服务
```

gRPC-Gateway 可以根据服务定义生成这个代理；Envoy 的转码过滤器则读取服务描述和 HTTP 映射。[gRPC-Gateway](https://grpc-ecosystem.github.io/grpc-gateway/)、[Envoy gRPC-JSON 转码](https://www.envoyproxy.io/docs/envoy/latest/configuration/http/http_filters/grpc_json_transcoder_filter)

这里的转换仍然存在，只是大量工作由声明和工具完成。它和“业务服务自身接收 HTTP，再直接进入业务实现”不是同一个部署结构，不能混着理解。

### 11.5 为什么没有一个自动消除全部取舍的终极方案

我真正想要的是统一接口定义、统一客户端能力，同时又让网关不用手写大量协议适配。这些目标可以在相当程度上结合。

但仍然要声明 `/users/123` 对应哪个方法、`123` 应该绑定哪个字段、错误如何转成 HTTP 响应。工具可以自动生成处理代码，映射信息仍然要有人定义。

JSON 和 Protobuf 也不会因为来自同一个契约，就免去编解码和表示差异。外部需要聚合或改变业务语义的接口，也未必能与内部 RPC 一一对应。

还有一个认识需要纠正：RPC 框架并不天然拒绝 HTTP API。Dubbo 3.3 起的 Triple 已提供 REST 风格访问，可以通过注解定义 HTTP 路径和方法。[Dubbo REST 访问说明](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/protocols/rest/)

**统一框架、统一契约，以及服务暴露哪些网络入口，可以分别决定。** 因此，全 HTTP、网关转 RPC、服务双入口，也不应该被理解成先后淘汰的三代技术。

## 十二、多版本共存这轮改造，让这些边界更加具体了

之前我们从灰度发布切入，发现项目只能保留一个版本的服务路由清单。那时我就意识到，问题不只是加一个灰度比例，而是整个调用体系有没有认识“服务的不同版本可以同时存在”。

把今天的认识接回去，可以看到几件彼此配合、但职责不同的事情：

| 信息或机制 | 在我们项目里负责什么 |
| --- | --- |
| Dubbo 注册与发现 | 目标接口、版本等条件对应哪些可调用实例 |
| 每个服务版本的 Manifest | 这个版本向网关提供哪些路径、访问要求和 RPC 调用信息 |
| catalog | 网关需要发现哪些已发布版本的清单 |
| traffic | 默认使用哪个版本，哪些用户进入灰度版本 |
| 网关本地路由快照 | 把加载和校验后的信息组织成请求可以快速查询的结构 |

Nacos 可以同时承担注册中心和配置中心的角色，但实例注册与路由契约发布仍然是两件事情。

这轮改造中，服务发布版本被我们用来串起版本清单与 Dubbo 调用目标。`serviceVersion` 与对应的 Dubbo version 保持一致，是项目明确制定的约定，不是说所有项目的发布版本与 RPC 接口版本都天然相同。

请求处理因此可以被我清楚地表达为：

```text
HTTP 方法 + 路径
    ↓
确定所属服务，并固定本次查询使用的快照
    ↓
按需识别用户，应用默认版本和灰度规则
    ↓
取得选中版本的 Route
    ↓
使用这个版本的访问要求、参数类型与 RPC 目标完成调用
```

**框架负责找到并调用目标版本的实例，我们的策略决定这次请求应该选择哪个版本。** 接入 RPC 框架，并不意味着它自动理解我们的用户白名单、灰度比例和外部路径归属。

每个版本保存自己的完整路由调用清单，是我明确认同的设计。即使内容接近，也让它们分别归属于各自版本；选中新版后缺少接口，就按缺少处理，不借用旧版契约悄悄回退。

但这种独立清单不等于完整的 DTO 字段 Schema，也不会自动把旧客户端的 `phone` 改成新契约的 `mobile`。**允许不同契约共存，与请求本身能否符合选中版本的契约，仍然要分别处理。**

同样，有灰度规则不意味着访问者必须登录。匿名请求可以走默认版本，再按照选中路由本身的权限要求处理。灰度选版和访问权限是不同的工作。

这些规则可以在 HTTP API 路线中实现，也可以在 RPC 路线中实现。RPC 的版本字段只是我们可利用的一项能力，契约发布和流量政策依然需要整个项目有明确设计。当前约定见[网关契约与多版本说明](/Users/zhemengchen/group-buy-market/deploy/nacos/GATEWAY-API.md)。

## 十三、APISIX 能做这些，是否意味着我的 Go 网关没有意义

这个质疑贯穿了之前不少讨论。我担心过：做完以后，别人会不会说这些工作现成网关都能做，自研只是重复劳动？

现在我更愿意把两个问题分开：

**生产项目是否值得自行维护一个网关，需要比较需求覆盖、定制成本、团队能力、部署维护和现成产品。** 现成产品确实能承担很多工作，也能通过插件扩展。APISIX 就提供外部插件机制，允许将自定义逻辑接入网关处理链。[APISIX 外部插件](https://apisix.apache.org/docs/apisix/external-plugin/)

但定制能力被放进插件或者外部处理程序，并不意味着业务入口需要的工作自动消失。它只是换了实现和维护的位置。能不能覆盖我们现有的调用与类型契约，也应该按具体插件能力验证，不能只看“支持 Dubbo”几个字。

**我的项目还有一个明确目标：在自己的能力范围内，尽可能真实地组织一个大项目，并通过 Go 网关实践跨语言服务调用。**

因此，我不需要证明 APISIX 永远无法替代它，才能说明这个项目有价值。真正留下的是我是否理解：

- 服务调用需要哪些契约与机制。
- 网关应该承担哪些职责，哪些职责可以交回业务服务。
- 多版本配置、请求选版与实例发现如何配合。
- 一次请求的身份、参数、错误和观测如何贯穿整条链路。
- 哪些机制值得统一，哪些扩展应当局部化。

这些理解能够迁移到别的网关、别的语言和别的框架上。

路由热更新与特殊逻辑发布也要分别看。配置可以动态告诉网关“调用谁”，新的业务适配动作仍然需要一段实现。把它做成 Go 代码、插件或者脚本，改变的是交付和运行形式，不能仅凭是否热更新就判断设计有没有价值。

## 十四、把几种组织方式放在一张图景里

下面是在整理常见组合，不是在划分互斥且穷尽所有可能的技术阵营。同一个项目也可以在不同链路上混合采用。

| 组织方式 | 内部调用 | 外部 HTTP 如何进入 | 团队主要需要关注什么 |
| --- | --- | --- | --- |
| HTTP API，各团队分别组合工具 | 普通 HTTP API | 网关转发到服务 HTTP 入口 | 契约和公共调用行为不要漂移 |
| HTTP API，统一契约和调用工具 | 普通 HTTP API，客户端可生成或代理 | 网关转发到服务 HTTP 入口 | 统一工具链、规范与治理集成 |
| 后端 RPC 入口，网关适配 | Dubbo、gRPC 等 RPC 调用 | 网关或代理转换契约、参数与结果 | 框架复用收益与集中适配成本 |
| 统一框架提供 HTTP、RPC 双入口 | 内部可以使用 RPC | 网关转发 HTTP，由服务端框架绑定参数 | 共享业务实现；可由多个 Server 或同一协议栈承接 |

选型时，我现在会先问这些更具体的问题：

1. **调用方是谁？** 都是内部可控服务，还是还有浏览器、脚本和外部合作方？
2. **内外契约有多接近？** 可以直接转发，还是本来就需要聚合、字段转换和特殊响应？
3. **团队需要统一到什么程度？** 统一接口定义就够，还是希望复用完整调用和治理机制？
4. **现成工具覆盖到哪里？** 要核对实际使用语言、版本和协议，不能只看产品名称。
5. **主要约束是什么？** 接入效率、维护成本、吞吐、延迟、带宽或流式通信，优先级可能不同。
6. **复杂度放在哪里最合适？** 网关、业务服务入口、公共 SDK、生成代码或者基础设施，各有维护者。

也不能凭自己接触更多 Dubbo 项目，就推断其他路线不流行；更不能只凭“JSON 看起来大”或者“业务慢在数据库”，就替所有场景完成性能判断。

**一个方案的优点有多大，取决于项目是否真的需要这些优点；一个成本能不能接受，也取决于它被放在了哪里、由谁长期维护。**

### 14.1 我们为什么继续使用 Dubbo，是可以说明白的

我们的项目主要由 Java 业务服务构成。内部围绕 Java 接口和 DTO 协作，使用 Dubbo 的服务发现、负载均衡与版本机制，是一条直接、可以执行的路线。

对外 HTTP 的适配集中在 Go 网关，普通接口通过泛化调用机制处理，少数接口通过 behavior 定制。这个设计增加了一部分参数、返回值和错误映射工作，但在我们当前需求下是明确且可以接受的成本。

Go 业务服务也可以接入 Dubbo 体系。需要按选定的协议、SDK 和契约对齐数据、错误与元信息，但不要求所有业务服务必须使用 Java。我们已经采用 Go 网关与 Java 服务协作的结构，也因此有了真实的跨语言工程问题可以学习和验证。

**因此，我们选择 Dubbo 有具体理由。认识到 HTTP API 和双入口方案同样成立，并不会让当前方案失去合理性。**

截至本次整理，我们实际采用的仍然是 dubbo 协议和 Hessian2。Triple、gRPC 和服务双入口，是这次建立全景认知时理解的其他可选组织方式。

## 十五、我最后形成的认识

微服务首先拆分的是业务能力的交付与运行生命周期。拆分以后，服务之间才需要通过明确的通信契约继续协作。**微服务不要求固定使用哪一款 RPC 框架，也不要求所有服务都使用普通 HTTP API。**

HTTP API 本身就是一套完整可用的服务通信范式。它可以跨语言，可以使用高效的通信实现，也可以配合统一契约、生成工具和治理组件。它的自由度很高，团队也因此需要对统一程度作出选择。

RPC 框架的重要价值，是把服务方法、消息与调用过程中的一部分机制组织到统一体系里。通信效率是它可能带来的收益，调用规则和工程能力的复用同样重要。

契约可以直接写在 Java 接口与 DTO 里，也可以写成 `.proto` 或 OpenAPI，再生成各语言的代码。没有共享契约文件，也可以靠双方手工声明和映射对齐；代价是同步与验证更依赖开发过程。是否存在契约，与是否采用统一的生成工具，是两个问题。

公司级统一还包括框架周围的服务发现、身份、配置、观测和发布机制。一个公司可以先把多种框架接入共同治理，再逐步统一协议；每一次实际调用，仍然需要共同支持的契约和通信方式，或者明确的适配。

网关需要承担多少适配工作，取决于外部接口与内部调用契约之间有多少差异。HTTP 转发可以少做业务报文处理，HTTP 到 RPC 则需要适配；生成工具和服务双入口，又可以改变这部分工作的位置与维护方式。

统一机制和普通 HTTP 入口能够同时存在。全 HTTP 加统一工具链是一种结合；更接近我真实目标的，是由一套框架组织异构服务的注册、发现和内部调用，同时直接提供外部 HTTP API。双入口既可以通过多个 Server 实现，也可以像 Triple REST 一样由已有协议栈承接。它们能够兼得一些好处，也分别承担契约、编码和运行维护的成本。

**我以前容易把一个框架当成微服务架构本身。现在我更关心：双方约定了什么，调用是怎么完成的，框架包办了哪些工作，剩下的复杂度最后落在谁身上。**

以后再遇到一个陌生方案，我可以沿着一次具体调用把它拆开：

```text
谁定义契约？
谁把契约分发或生成为各语言能使用的代码？
谁维护节点信息？
谁选择节点和版本？
谁把参数编码成报文？
线上类型怎样还原为本地对象？
谁在服务端定位并执行业务？
谁处理结果、失败和调用生命周期？
外部请求与内部契约的差异，在哪里被处理？
```

这些问题能回答清楚，再回头看框架名字、协议特性和配置选项，就有了可以安放它们的位置。
