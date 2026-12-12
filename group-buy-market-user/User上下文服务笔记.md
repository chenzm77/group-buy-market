# User 上下文服务笔记

整理日期：2026-11-17。本文依据当前源码，以及我们对 User、Address、聚合和领域服务的讨论整理。

这份笔记主要回答：User 上下文负责什么，为什么这样划分，内部有哪些模型，向外提供哪些业务用例，以及这些用例如何由领域行为实现。

## 一、这个上下文到底负责什么

**User 上下文负责用户档案和个人收货地址簿，并拥有这些业务事实的主权。**

说白了，我们把“这个用户的基础资料是什么”“他保存了哪些收货地址”“当前默认地址是哪一个”这些事情收拢在这里。其他上下文需要这些能力时，通过 User 公开的契约请求它完成相应操作。

在本项目里，User 这组业务能力被组织成一个限界上下文，并由一个微服务承载。这是项目采用的划分方式。

当前能力可以分成两组：

| 能力 | 当前提供的内容 |
| --- | --- |
| 用户档案 | 按手机号创建或复用用户；查询用户；读取和修改个人资料；管理员封禁账号；批量查询用户 |
| 个人地址簿 | 查询、新增、编辑、删除地址；设置默认地址；检查地址归属 |

管理员通过 `POST /api/admin/users/ban` 按公开用户 ID 封禁账号。User 在同一事务写入禁用状态和 UserBanned 出站事件，提交后调用 Auth 同步 Redis 标记，标记写入成功后接口才返回成功。Auth 也会消费 UserBanned，覆盖提交后进程退出或 RPC 失败的情况。两条路径都幂等写入永久标记，重复封禁也能补写。账号状态写入后禁止登录和刷新，标记写入后网关开始拒绝该账号的已有登录。昵称、头像继续由 User 的资料接口读取和更新。

### 与 Auth 的分工

User 中的用户，表达的是用户档案和账号基础信息；Auth 中的用户身份，表达的是认证和 Session 所需的信息。

例如，首次登录可能需要创建用户：Auth 判断认证是否通过，再通过 User 的契约请求创建用户。新用户如何初始化、同一个手机号能否重复创建，由 User 负责。

源码中的 Auth 防腐实现 `UserServiceProfileProvider` 就是这样协作的：它调用 User 的查询、创建接口，再把响应转换为 Auth 自己的 `UserPrincipal`。

因此，User 保存手机号，不代表它要承担短信验证、登录、刷新凭证和 Session 管理。用户资料与认证身份属于不同的业务语境。

地址也有类似区分：这里维护的是用户可以持续修改的地址簿；交易所需的收件信息快照，表达的是某次交易当时采用的地址，具有另一套生命周期。

## 二、上下文内部为什么划出 User 和 Address

User 上下文内部包含两个主要业务模型：

- `UserEntity`：表达用户档案和账号基础信息。
- `AddressEntity`：表达某个用户保存的一条收货地址。

这两个模型都和同一个人有关，但它们各自承载的业务事实不同。

修改昵称和头像，是在维护用户资料；修改收件人、电话和街道，是在维护某条地址。一个用户可以保存多条地址，每条地址都有自己的身份，并且可以独立修改和删除。

所以，我们选择让它们分别作为**单实体聚合**：

| 聚合 | 聚合根 | 对应仓储 |
| --- | --- | --- |
| 用户聚合 | `UserEntity` 自身 | `IUserRepository` |
| 地址聚合 | `AddressEntity` 自身 | `IAddressRepository` |

**单实体聚合并不需要额外创建一个包装类。实体自己就是聚合根，类名放在 `entity` 包下也不改变这个角色。**

### 为什么没有把用户和所有地址捏成一个大聚合

主要依据是两者相对独立的修改需求，以及当前没有必须同时修改用户资料和地址信息才能成立的业务规则。

修改地址时，一般不需要同时修改昵称和头像；修改用户资料时，也不需要重新保存整份地址簿。`AddressEntity` 通过 `userId` 表达归属，`UserEntity` 内部没有维护地址集合。

用户资料和地址是否经常一起查询，可以作为使用情况的参考，但读取组合与聚合边界是两件事。即使以后需要在一个页面同时展示它们，也可以通过查询组合完成。

我们这里的选择是：**两个模型保持独立，需要协作的行为交给领域服务组织。**

其中默认地址有一条特殊规则：同一用户的多条地址，最多只有一条被标记为默认。这是跨多个 Address 实例的规则。当前通过领域服务组织跨地址修改，再由本地事务和用户行锁共同保障，采用了跨多个地址实例的同步事务。这是针对当前规则简单、写入低频的工程选择。

## 三、两个模型分别表达什么

### UserEntity：用户档案

| 信息 | 业务含义 |
| --- | --- |
| `id` | 系统内部用户标识，用于关联和内部调用，由号段生成器分配 |
| `publicUserId` | 对外公开的用户标识，当前使用去掉连字符的 UUID |
| `phone` | 当前创建和查找用户的唯一手机号 |
| `nickname`、`avatar` | 用户可以维护的个人资料 |
| `role`、`status` | 用户角色与正常、禁用状态 |

`UserEntity` 当前有三个明确的方法：

| 模型行为 | 负责的规则 |
| --- | --- |
| `initNewUser(defaultAvatarUrl)` | 初始化昵称、头像、普通用户角色和正常状态 |
| `updateProfile(nickname, avatar)` | 非空且非空字符串的昵称才替换原昵称；头像非 null 时替换，允许空字符串 |
| `isBanned()` | 判断当前状态是否为禁用 |

初始化昵称使用“用户”加手机号末四位；默认头像由外部配置传入，没有配置时使用空字符串。

这些规则放在模型上，是因为它们直接描述一个用户自身应当怎样初始化、怎样改变。

### AddressEntity：地址簿中的一条地址

| 信息 | 业务含义 |
| --- | --- |
| `id` | 这条地址自己的身份，由号段生成器分配 |
| `userId` | 地址属于哪个用户 |
| 收件人姓名、电话 | 这条地址对应的收件信息 |
| 省、市、区、详细地址 | 收货位置 |
| `isDefault` | 当前是否被选为该用户的默认地址 |

这里选择实体，是因为用户可以持续维护“同一条地址”：即使收件人或街道发生变化，它仍然由同一个地址 ID 标识。

当前 `AddressEntity` 比较薄。源码保留了 `markAsDefault()`，它只修改当前对象的标记；实际默认地址切换没有调用这个方法，而是通过 `AddressServiceImpl` 协调仓储更新多条记录。

**只修改一个对象的默认标记，无法同时保证其他地址的默认标记已被清除。** 这个规则需要在多个地址之间协调。

当前领域模型没有单独抽出地址值对象、领域事件或独立的地址簿聚合对象。本文按现有实现理解这些职责。

## 四、上下文对外提供哪些业务用例

业务用例表达的是“调用方希望 User 完成什么事情”。这些用例统一由 `UserApplicationService` 承接，对外通过 RPC 契约公开。

### 面向当前登录用户的七个用例

| 用例 / 方法 | 对外入口 | 完成的事情 |
| --- | --- | --- |
| 查看个人资料 `getProfile` | `GET /api/users/profile` | 返回当前用户资料；用户不存在或被禁用时失败 |
| 修改个人资料 `updateProfile` | `PATCH /api/users/profile` | 修改昵称、头像 |
| 查看地址簿 `listAddresses` | `GET /api/users/addresses` | 返回当前用户的地址列表 |
| 新增地址 `addAddress` | `POST /api/users/addresses` | 创建属于当前用户的地址，决定初始默认标记 |
| 编辑地址 `updateAddress` | `PUT /api/users/addresses/update` | 修改指定地址的收件信息，不修改默认状态 |
| 删除地址 `deleteAddress` | `DELETE /api/users/addresses/delete` | 删除当前用户拥有的指定地址 |
| 设置默认地址 `setDefaultAddress` | `POST /api/users/addresses/default` | 将当前用户的一条地址设置为默认 |

这些 HTTP 入口由 API 契约上的 `@GatewayApi` 声明，实际经由网关转成 Dubbo 调用。User 服务的业务入口是 `UserServiceRpc`。

七个接口都声明需要登录。请求参数不接受操作人的 `userId`，Trigger 从 Dubbo attachment 中取得当前用户 ID，再作为显式参数交给 Application。编辑、删除和设置默认地址所需的地址 ID，则由请求 DTO 提供。

地址属于谁，仍然由领域服务检查。得到了一个地址 ID，不代表就有权修改它。

### 面向内部服务的五个用例

| 用例 / 方法 | 当前语义 |
| --- | --- |
| `queryUserById` | 按内部 ID 查询；不存在时抛出用户不存在异常 |
| `queryUserByPublicId` | 按公开 ID 查询；不存在时抛出用户不存在异常 |
| `queryUserByPhone` | 按手机号查找；不存在时返回 null |
| `createUserByPhone` | 已存在则复用，否则初始化并创建；Auth 验证码通过后直接调用此接口，并发创建收敛到同一用户 |
| `batchQueryUsers` | 根据一组内部 ID 批量返回查到的用户 |

这五个接口没有声明网关路由。它们服务于内部上下文协作。

当前个人资料响应 `UserProfileResponseDTO` 提供 `publicUserId`，不包含内部用户主键；内部响应 `UserResponseDTO` 同时包含内部 ID 和公开 ID，以满足内部关联、认证等需要。

## 五、这些用例由哪些领域行为实现

领域服务可以根据业务职责拆分。我们把用户相关行为放在 `UserServiceImpl`，地址相关行为放在 `AddressServiceImpl`，让两组职责分别保持内聚。

**领域服务与聚合、仓储都不要求一一对应。服务根据业务需要，使用同一上下文内的模型和仓储，完成领域行为。**

### UserServiceImpl：用户的领域行为

| 行为 | 领域服务承担的判断与处理 |
| --- | --- |
| 读取个人资料 | 确认用户存在，利用 `isBanned()` 检查状态 |
| 按标识查询用户 | 按内部 ID、公开 ID、手机号或一组 ID 取得用户，采用各接口约定的不存在语义 |
| 按手机号创建或复用用户 | 判断是否已存在；初始化新用户；保存；处理并发创建导致的唯一键冲突 |
| 修改个人资料 | 加锁读取用户；确认存在；调用实体的资料修改行为；持久化昵称和头像 |

例如，`initNewUser()` 负责一个新用户应当是什么初始状态；`createUserByPhone()` 则负责协调“查找、决定创建、初始化、保存、处理冲突”这一整个领域行为。

手机号创建依靠数据库唯一索引作为最终约束。两个请求都查到不存在时，其中一个插入成功，另一个遇到唯一键冲突后重新查询，返回已经创建的用户。仅有插入前的查询，不能防止并发重复创建。

### AddressServiceImpl：地址的领域行为

| 行为 | 领域服务承担的判断与处理 |
| --- | --- |
| 查询地址簿 | 检查用户存在，查询这个用户的地址列表 |
| 新增地址 | 检查并锁定用户；确定地址归属；按现有地址数量决定默认标记；保存 |
| 编辑地址 | 检查并锁定用户；检查地址存在且属于此用户；更新收件信息 |
| 删除地址 | 检查并锁定用户；检查地址归属；执行删除 |
| 设置默认地址 | 检查并锁定用户；检查目标地址归属；清除旧标记并设置新标记 |

地址相关规则需要准确区分：

1. 当前没有任何地址时，新增地址会成为默认地址。
2. 当前已有地址时，新增地址设为非默认，即使现有地址都没有被标为默认。
3. 编辑地址的收件信息，不改变它是否默认。
4. 设置默认地址时，清除该用户其他地址的默认标记。
5. 删除默认地址后，当前实现允许剩余地址都不是默认，不会自动选一条替代。

因此，现在维护的约束是**最多一个默认地址**，没有规定“只要存在地址，就必须始终有一个默认地址”。

### 为什么 AddressServiceImpl 可以使用 IUserRepository

它有两个明确用途：检查地址所属的用户是否存在，以及取得同一用户写操作共用的锁。

`AddressServiceImpl` 是负责地址管理行为的领域服务。User 和 Address 都在当前上下文内，服务根据行为需要访问这两个仓储，是一种有明确用途的协作。

仓储分别负责各自模型的持久化；领域服务负责组织需要这些模型参与的行为。两者的划分依据不同。

```mermaid
flowchart LR
    US["UserServiceImpl"] --> UR["IUserRepository"]
    AS["AddressServiceImpl"] --> UR
    AS --> AR["IAddressRepository"]
    UR --> U["UserEntity：用户聚合根"]
    AR --> A["AddressEntity：地址聚合根"]
    A -. "通过 userId 表达归属" .-> U
```

图中的归属关系由 ID 表达，`AddressEntity` 本身没有持有一个 `UserEntity` 对象引用。

## 六、Application、Domain 和基础设施如何分工

当前 User 的用例大多比较简单，Application 通常调用一次领域服务，就能完成主要业务工作。应用层保持轻薄，是这组业务复杂度的自然结果。

| 位置 | 当前职责 |
| --- | --- |
| `api` | 公开 RPC 接口、请求和响应 DTO；声明网关路由与访问要求 |
| `trigger` | 启动与装配入口；实现 RPC Provider；取得当前用户身份；在 RPC 边界归一化异常 |
| `app` | 承接完整业务用例；接收和返回 RPC DTO；转换领域模型；取得默认头像配置；划定写用例的事务边界 |
| `domain` | 用户和地址模型、领域行为、业务规则，以及仓储接口 |
| `infrastructure` | 实现仓储；映射领域模型与 PO；执行 MyBatis SQL；分配内部 ID 和公开用户 ID |
| `types` | 当前服务使用的状态常量、错误码等基础定义 |

Application 直接使用 RPC DTO 是本项目当前的选择。Domain 使用自己的实体模型，Repository 的基础设施实现再将实体与数据库 PO 相互转换。

领域服务在这一轮讨论中没有被改成“必须只访问一个仓储”的结构，也没有将地址加锁和用户检查上移到 Application。当前代码仍保留了上节图中的协作。

在更复杂的上下文里，领域服务可以使用本上下文定义的防腐接口取得外部能力；当前 User 服务没有这类外部业务依赖，也没有业务 MQ 生产流程。这些并不是每个服务都必须配备的组成部分。

## 七、一致性规则如何真正落实

领域服务说明操作要怎样发生；事务、锁和数据库约束保证多个请求同时发生时仍然正确。

### 同一用户的写入采用共同的加锁顺序

资料修改，以及地址新增、编辑、删除、设置默认地址，都从 Application 的事务入口进入。领域服务在读取并修改相关状态之前，调用 `queryUserByIdForUpdate(userId)`，底层对用户记录执行 `SELECT ... FOR UPDATE`。

用户记录在这里是一个稳定存在的加锁位置：用户还没有地址时，也能协调两个并发的新增地址请求。

这个方案的关键，是所有相关写入口共同遵守“先锁用户，再处理资料或地址”的约定。锁持续到事务提交或回滚；同一用户的资料修改与地址修改也会相互等待。

设置默认地址的执行过程是：

```text
Application 开启事务
→ AddressService 锁定用户
→ 查询目标地址并检查归属
→ 清除该用户已有的默认标记
→ 设置目标地址为默认
→ 全部成功后提交；失败时回滚
```

如果最后设置新默认失败，前面清除旧默认的操作也会回滚。写入未生效时，服务抛出异常，结束这次用例。

### 修改 SQL 也限制各入口能改变哪些字段

普通资料修改只更新昵称和头像，不回写手机号、角色和状态。加锁读取保证了两个分别修改昵称、头像的请求依次看到前一个请求已提交的结果。

普通地址编辑的 SQL 不更新 `is_default`。默认状态由默认地址相关行为专门维护，避免把先前读取到的旧标记再次写回。

### 并发注册使用唯一索引收敛

按手机号创建用户没有在 Application 中套用上述用户行锁事务。用户尚未存在时没有对应记录可锁，当前采用手机号唯一索引与冲突后重查的处理。

这些机制各自解决具体问题：用户行锁协调已有用户的写入，手机号唯一索引防止重复创建，事务保证默认地址切换整体提交或整体回滚。

本次规则由 `UserWriteConcurrencyTest` 验证，包括并发新增第一条地址、并发切换默认地址、并发修改昵称与头像，以及切换失败回滚。测试使用真实应用事务、领域服务和 Mapper，数据库为 H2；真实 MySQL 联调仍是另一项验证。

## 八、从这个服务里留下的建模认识

User 这个上下文的业务相对简单，但它仍然有明确的模型主权、用例和规则。

用户档案和个人地址簿被放进同一个上下文，是因为我们选择让它统一负责这些用户基础信息；上下文内部再根据不同业务事实和修改需求，划出 User 与 Address 两个独立模型。

两者各自作为单实体聚合，各有一个仓储。领域服务围绕用户资料管理、地址管理这些业务职责组织行为，可以使用当前上下文内需要的模型和仓储。遇到默认地址这种跨多条地址的同步规则，就明确通过领域服务、事务和锁来落实。

**这份设计的重点，是让每一项业务事实、每一个用例、每一条规则以及它所依赖的一致性保障，都能在代码里找到清楚的位置。**

## 源码阅读入口

| 入口 | 阅读目的 |
| --- | --- |
| [RPC 契约 IUserService](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-api/src/main/java/com/github/chenzm77/user/api/IUserService.java) | 查看上下文对外公开的十二个用例，以及七条网关路由 |
| [UserApplicationService](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-app/src/main/java/com/github/chenzm77/user/app/user/UserApplicationService.java) | 查看 DTO 转换、用例委托与事务边界 |
| [UserEntity](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-domain/src/main/java/com/github/chenzm77/user/domain/user/model/entity/UserEntity.java) | 查看用户状态、初始化和资料修改规则 |
| [AddressEntity](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-domain/src/main/java/com/github/chenzm77/user/domain/user/model/entity/AddressEntity.java) | 查看地址身份、用户归属和收件信息 |
| [UserServiceImpl](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-domain/src/main/java/com/github/chenzm77/user/domain/user/service/impl/UserServiceImpl.java) | 查看用户创建、查询和修改行为 |
| [AddressServiceImpl](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-domain/src/main/java/com/github/chenzm77/user/domain/user/service/impl/AddressServiceImpl.java) | 查看地址归属校验、默认地址规则和仓储协作 |
| [IUserRepository](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-domain/src/main/java/com/github/chenzm77/user/domain/user/repository/IUserRepository.java) | 查看用户仓储提供的读取、加锁、保存与资料更新能力 |
| [IAddressRepository](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-domain/src/main/java/com/github/chenzm77/user/domain/user/repository/IAddressRepository.java) | 查看地址仓储与默认标记更新能力 |
| [UserServiceRpc](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-trigger/src/main/java/com/github/chenzm77/user/trigger/rpc/UserServiceRpc.java) | 查看当前用户身份如何从协议上下文进入应用用例 |
| [用户与地址表结构](/Users/zhemengchen/group-buy-market/group-buy-market-user/docs/sql/v1.0/V100__user_schema.sql) | 查看手机号唯一约束与地址默认标记的存储方式 |
| [UserWriteConcurrencyTest](/Users/zhemengchen/group-buy-market/group-buy-market-user/group-buy-market-user-trigger/src/test/java/com/github/chenzm77/user/trigger/user/UserWriteConcurrencyTest.java) | 查看并发场景及事务回滚的验证 |

阅读时注意：`api.IUserService` 是公开 RPC 契约，`domain.user.service.IUserService` 是内部领域服务接口。二者名字相同，承担的职责不同。
