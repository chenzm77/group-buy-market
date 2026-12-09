# DDD 分层规范诊断书：Domain 与 Application 职责边界

> 本文记录早期分层讨论。项目现行约定将跨上下文 ACL 的定义与调用放在应用层，聚合仓储接口放在领域层。见[当前项目的分层约定](../DDD的本质-从规范化分层到有边界的业务模型.md#application把领域能力组织成业务用例)。

## 1. 结论先行

你当前的六模块方向是合理的：

```text
api：RPC 契约和 DTO
trigger：入口层，RPC provider / MQ consumer
application：用例编排层
domain：领域模型和领域规则
infrastructure：技术实现层，Repository/ACL/MQ/DAO 实现
types：异常、枚举、常量等基础类型
```

但当前四个服务里确实存在一个不统一点：

```text
DomainService 的语义不一致。
```

有的服务是：

```text
一个 domain service 编排整个 domain 的业务流程
```

有的服务是：

```text
每个聚合根下面各有一个 domain service
```

这两种都能跑，但长期会导致团队理解混乱。

我建议你统一成下面这套规则：

```text
1. 聚合根负责聚合内一致性规则。
2. DomainService 负责跨聚合、跨实体且仍属于领域规则的业务逻辑。
3. ApplicationService 负责用例编排、事务边界、DTO 转换、调用 Repository/ACL/MQ。
4. DomainService 不直接依赖 infrastructure 实现，但可以依赖 domain 层定义的 Repository/ACL 接口。
5. 如果你想更纯粹，可以让 ApplicationService 调 Repository/ACL，再把领域对象交给 DomainService，但这会让 app 层更厚。
6. 当前项目建议采用“DomainService 可以依赖 Repository/ACL 接口”的务实 DDD 方案。
```

---

## 2. 先明确一个关键点

你提出的设想是：

```text
domain service 不调用 repository，不调用防腐层。
application service 调用 infrastructure 和 domain service 来实现完整功能。
```

这个想法偏“纯领域模型”风格。

它有优点：

```text
domain 很纯
领域逻辑容易单测
domain service 只处理传入的领域对象
```

但在你的项目里，如果完全这样做，会有一个问题：

```text
ApplicationService 会变得很厚。
```

因为很多用例都需要：

```text
查聚合
查外部依赖
调用领域逻辑
保存聚合
发布事件
```

如果 DomainService 完全不碰 Repository，那么这些都要放到 ApplicationService。

结果可能从：

```text
DomainService 变胖
```

变成：

```text
ApplicationService 变胖
```

所以这里不是绝对对错，而是取舍。

---

## 3. 我建议采用的标准分工

### 3.1 Entity

实体负责自己的状态和自包含业务行为。

例如：

```text
TeamMember.bindOrder
TeamMember.markPaid
TeamMember.cancel
TeamMember.refund
```

实体方法应该表达业务行为，而不是简单 setter。

---

### 3.2 Aggregate Root

聚合根负责聚合内一致性。

例如 `GroupTeam`：

```text
open
joinable 判断
paidCount 变化
是否成团
timeout
close
```

凡是需要保证同一个聚合内部状态一致的规则，应放在聚合根。

---

### 3.3 DomainService

DomainService 负责：

```text
1. 不适合放进单个实体/聚合根的领域规则。
2. 跨多个聚合的领域逻辑。
3. 需要多个 Repository 协作才能表达的领域行为。
4. 仍然属于业务规则，而不是技术编排的逻辑。
```

例如 groupbuy：

```text
occupyTeamSeat
memberPaid
closeTimeoutTeam
```

这些逻辑涉及：

```text
GroupTeam
TeamMember
TeamRepository
领域事件
```

放在 `GroupBuyDomainService` 是可以解释的。

---

### 3.4 ApplicationService

ApplicationService 负责：

```text
1. 一个外部用例的入口编排。
2. 事务边界。
3. DTO ↔ Domain Model 转换。
4. 调用 DomainService。
5. 调用 ACL 获取外部上下文数据。
6. 调用 Repository 保存领域结果。
7. 发布 MQ / 领域事件。
8. 处理降级、幂等、日志等应用级策略。
```

ApplicationService 不应该承载复杂领域判断。

它更像：

```text
用例协调器
```

---

## 4. DomainService 到底能不能调用 Repository

这是你当前最关键的疑问。

我的判断：

```text
可以，但要限定为调用 domain 层定义的 Repository 接口，而不是 infrastructure 实现。
```

也就是说，下面是合理的：

```java
public class GroupBuyDomainServiceImpl implements GroupBuyDomainService {

    private TeamRepository teamRepository;

    public TeamMember occupyTeamSeat(...) {
        GroupTeam team = teamRepository.findById(teamId);
        // domain logic
        teamRepository.saveMember(member);
    }
}
```

因为 `TeamRepository` 是 domain 层接口。

不合理的是：

```java
private TeamMapper teamMapper;
private RedisTemplate redisTemplate;
private IGoodsService goodsService;
```

这些 infrastructure 细节不应该进入 domain。

---

## 5. DomainService 能不能调用 ACL

也可以，但要谨慎。

如果某个领域规则必须依赖外部上下文，例如：

```text
auth 登录时需要查询 user-service 获得 UserPrincipal
```

那么 domain 层可以定义：

```text
UserProfileProvider
```

由 infrastructure 实现。

DomainService 依赖的是：

```text
domain/session/acl/UserProfileProvider
```

不是直接依赖：

```text
IUserService
UserResponseDTO
```

这个是可以接受的。

但如果外部调用只是页面聚合、展示补充、非领域规则，建议放 ApplicationService。

例如 goods 查询商品详情时调 groupbuy：

```text
商品详情聚合拼团统计
```

这更像应用层编排，不是商品领域规则，所以应该放：

```text
GoodsApplicationService
```

而不是 `ProductDomainService`。

---

## 6. 两种 DomainService 粒度怎么选

你现在有两种风格：

### 6.1 整个 domain 一个 DomainService

例如 groupbuy：

```text
domain/service/GroupBuyDomainService
```

优点：

```text
跨聚合编排方便
用例集中
适合拼团这种状态机强、流程强的领域
```

缺点：

```text
容易变成大 Service
不同聚合的逻辑容易混在一起
```

### 6.2 每个聚合一个 DomainService

例如 goods：

```text
product/service/ProductDomainService
activity/service/ActivityDomainService
index/service/SpuIndexDomainService
```

优点：

```text
聚合边界清晰
服务职责更小
适合商品这种多个子模型相对独立的领域
```

缺点：

```text
跨聚合编排容易落到 ApplicationService
ApplicationService 可能变胖
```

---

## 7. 推荐统一规则

不要强制所有服务都只有一个 DomainService，也不要强制每个聚合都一个 DomainService。

统一规则应该是：

```text
按业务用例和聚合协作复杂度设置 DomainService。
```

具体规则：

```text
1. 如果一个服务只有一个核心聚合，或者业务流程高度围绕一个状态机，可以一个 DomainService。
2. 如果一个服务内部有多个相对独立的聚合，可以每个聚合一个 DomainService。
3. 如果存在明显跨聚合领域规则，可以额外建一个跨聚合 DomainService。
4. ApplicationService 只做用例编排，不承载复杂领域规则。
```

---

## 8. 对当前四个服务的诊断

## 8.1 Auth Service

Auth 当前适合：

```text
一个 AuthDomainService
```

因为它的核心就是：

```text
验证码
登录
自动注册
session
refreshToken
logout
```

主要围绕：

```text
AuthSession
RefreshToken
UserPrincipal
```

这里一个 DomainService 是合理的。

它可以依赖：

```text
AuthSessionRepository
SmsVerifyProvider
UserProfileProvider
```

这些都是 domain 接口。

ApplicationService 负责：

```text
DTO 转换
调用 AuthDomainService
返回 AuthTokenIssueResultDTO
```

---

## 8.2 User Service

User 也可以一个 DomainService，或者按聚合拆：

```text
UserDomainService
AddressDomainService
```

如果当前用户逻辑不复杂，一个 UserDomainService 足够。

如果地址规则后续复杂，可以拆出 AddressDomainService。

---

## 8.3 Goods Service

Goods 当前更适合多 DomainService：

```text
ProductDomainService
ActivityDomainService
SpuIndexDomainService
```

因为 goods 内部有多个相对独立模型：

```text
SPU/SKU/SpecKey/SpecValue
商品活动基础配置
商品搜索索引
```

但是商品详情查询这种聚合：

```text
商品 + 活动 + groupbuy 动态统计
```

不应该放 DomainService。

它是应用层查询用例，应由：

```text
GoodsApplicationService
```

编排。

---

## 8.4 GroupBuy Service

GroupBuy 当前适合一个核心 DomainService：

```text
GroupBuyDomainService
```

因为拼团强流程、强状态机：

```text
开团
参团
绑定订单
支付
成团
取消
退款
超时关团
```

这些围绕：

```text
GroupTeam
TeamMember
```

形成连续状态机。

一个跨聚合 DomainService 是合理的。

但注意：

```text
serveForShopDetail
```

这个接口是查询读模型，不是核心领域行为。

它更适合放 ApplicationService 或 QueryService，而不是 GroupBuyDomainService。

建议后续拆出：

```text
GroupBuyQueryService
```

或：

```text
GroupBuyApplicationService#serveForShopDetail
```

直接编排：

```text
ActivityStatsRepository
TeamRankingRepository
TeamRepository
```

因为它是 CQRS 查询侧，不是领域状态转移。

---

## 9. Query 类逻辑怎么放

这是你项目里一个需要统一的点。

DDD 不一定要求所有查询都进 DomainService。

查询分两类：

### 9.1 需要领域规则的查询

例如：

```text
查询一个订单是否可取消
查询一个团是否可加入
```

这种可以进入 domain。

### 9.2 纯展示查询 / 读模型查询

例如：

```text
商品详情
拼团活动动态统计
top10 可参团 team
商品搜索
```

这种可以放：

```text
ApplicationService
QueryService
ReadModelService
```

不一定经过 DomainService。

所以 groupbuy 的：

```text
serveForShopDetail
```

更像查询侧应用服务，不是领域服务。

---

## 10. 推荐的统一分层规范

### 10.1 Trigger

```text
RPC provider
MQ consumer
HTTP adapter，未来 gateway 才有
```

职责：

```text
参数接收
上下文读取
调用 ApplicationService
异常透出或过滤器处理
```

不写业务规则。

---

### 10.2 Application

职责：

```text
用例编排
事务控制
DTO 转换
调用 DomainService
调用 Repository/ACL 接口
发布事件
查询侧聚合
降级策略
```

可以依赖：

```text
domain
infrastructure 提供的 Spring bean，但类型最好是 domain 接口
```

---

### 10.3 Domain

职责：

```text
领域模型
聚合根
实体
值对象
领域服务
领域事件
Repository 接口
ACL 接口
```

可以依赖：

```text
types
```

不依赖：

```text
api DTO
Mapper
PO
Dubbo API
RedisTemplate
RocketMQTemplate
外部服务 DTO
```

---

### 10.4 Infrastructure

职责：

```text
Repository 实现
ACL 实现
DAO/Mapper
PO 转 Domain
外部 RPC DTO 转 Domain VO
MQ Publisher 实现
Redis/ES/MyBatis/RocketMQ 技术实现
```

---

## 11. 最终建议的调用方向

### 命令用例

```text
Trigger
  → ApplicationService
  → DomainService
  → Repository/ACL 接口
  → Infrastructure 实现
```

### 查询用例

可以是：

```text
Trigger
  → ApplicationService / QueryService
  → Repository/ACL 接口
  → Infrastructure 实现
```

不强制经过 DomainService。

### 领域事件投影

```text
ProjectionConsumer
  → ProjectionRepository
```

可以不经过 ApplicationService。

---

## 12. 对你设想的最终评价

你的设想中正确的部分：

```text
1. Entity 负责自包含业务行为。
2. Aggregate Root 负责聚合内一致性。
3. DomainService 负责跨聚合业务逻辑。
4. ApplicationService 负责业务逻辑和技术实现之间的编排。
5. Infrastructure 负责技术实现和外部适配。
6. 防腐层接口放 domain，实现放 infrastructure。
```

需要调整的部分：

```text
1. DomainService 不一定完全禁止调用 Repository/ACL 接口。
2. DomainService 禁止依赖的是 infrastructure 具体实现，不是 domain repository 接口。
3. 查询侧读模型不一定要放 DomainService。
4. 不要强制每个聚合都有 DomainService。
5. 不要强制整个 domain 只有一个 DomainService。
```

---

## 13. 最终统一方案

建议你在项目里统一采用：

```text
DomainService = 领域规则服务，不是所有用例服务。
ApplicationService = 用例编排服务。
QueryService = 查询读模型编排服务，可选。
```

DomainService 粒度规则：

```text
1. 单核心状态机服务：一个核心 DomainService。
2. 多聚合相对独立服务：每个聚合一个 DomainService。
3. 有跨聚合领域规则：新增跨聚合 DomainService。
4. 纯查询聚合：放 ApplicationService 或 QueryService。
```

Repository/ACL 规则：

```text
1. 接口放 domain。
2. 实现放 infrastructure。
3. DomainService 可以依赖 domain 接口。
4. ApplicationService 也可以依赖 domain 接口。
5. 任何层都不要依赖 infrastructure 具体类。
```

---

## 14. 对当前项目的调整建议

### Auth

保持一个 `AuthDomainService`。

### User

保持一个 `UserDomainService`，后续地址复杂再拆。

### Goods

保持：

```text
ProductDomainService
ActivityDomainService
SpuIndexDomainService
```

商品详情聚合 groupbuy 放 `GoodsApplicationService`。

### GroupBuy

保留：

```text
GroupBuyDomainService
```

负责命令型状态转移：

```text
occupyTeamSeat
bindOrder
memberPaid
cancelMember
refundMember
closeTimeoutTeam
```

将：

```text
serveForShopDetail
```

后续从 DomainService 中移出，放 ApplicationService 或 QueryService。

---

## 15. 最终结论

你不需要追求一种机械统一：

```text
每个服务必须一个 DomainService
```

或者：

```text
每个聚合必须一个 DomainService
```

真正要统一的是语义：

```text
DomainService 只表达领域规则。
ApplicationService 表达用例编排。
Infrastructure 表达技术实现。
Repository/ACL 是 domain 定义的端口。
查询读模型可以不进入 DomainService。
```

这样统一之后，你的四个服务即使 DomainService 数量不同，也不会混乱。

因为统一的不是目录形态，而是职责边界。
