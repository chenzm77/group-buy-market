# Goods 连通 GroupBuy 商品详情修改计划

## 1. 目标

完善商品详情查询链路，让 goods-service 在查询商品详情时，通过防腐层调用 groupbuy-service 的：

```java
IGroupBuyService#serveForShopDetail
```

并将 `ShopDetailGroupResponseDTO` 转换为 goods 自己的领域/应用对象，避免 groupbuy 的 RPC DTO 直接进入 goods 的 domain 层。

---

## 2. 当前问题

当前 goods-service 已经有：

```text
domain/product/acl/GroupBuyActivityStatsProvider
infrastructure/adapter/acl/GroupBuyActivityStatsProviderImpl
```

但当前 provider 返回：

```java
Map<String, Object>
```

实现也只是：

```java
return Collections.emptyMap();
```

问题：

```text
1. Map 没有类型约束，字段容易写错。
2. groupbuy-service 的 ShopDetailGroupResponseDTO 已经完善，goods 侧应正式接入。
3. DTO 不应该进入 domain 层。
4. 当前 ActivityStatsDTO 字段和 groupbuy 返回字段不一致。
5. 商品详情以后可能还要展示 topWaitingTeams，当前 goods DTO 未承载。
```

---

## 3. 设计原则

### 3.1 防腐层必须存在

调用链：

```text
GoodsApplicationService
  → GroupBuyActivityProvider（domain ACL 接口）
  → GroupBuyActivityProviderImpl（infrastructure RPC 适配）
  → IGroupBuyService.serveForShopDetail
```

### 3.2 domain 层不依赖 groupbuy-api DTO

禁止：

```text
goods-domain 直接 import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO
```

### 3.3 infrastructure 负责 DTO 转换

允许：

```text
goods-infrastructure 引入 group-buy-market-groupbuy-api
```

由 infrastructure 将：

```text
ShopDetailGroupResponseDTO
  → goods domain ACL 返回对象
```

---

## 4. ACL 接口改造

### 4.1 重命名建议

当前：

```java
GroupBuyActivityStatsProvider
```

建议改成：

```java
GroupBuyShopDetailProvider
```

原因：

`serveForShopDetail` 返回的不只是 stats，还包括 topWaitingTeams。

如果暂时不想改名，也可以保留旧名，但返回值不要再用 `Map`。

### 4.2 新增 domain ACL 返回对象

新增：

```text
group-buy-market-goods-domain/src/main/java/com/github/chenzm77/goods/domain/product/model/vo/GroupBuyShopDetail.java
```

字段：

```java
private Long activityId;
private Long spuId;
private Integer successTeamCount;
private Integer activeTeamCount;
private Integer successMemberCount;
private Integer joinedMemberCount;
private List<GroupBuyTeamBrief> topWaitingTeams;
```

新增：

```text
group-buy-market-goods-domain/src/main/java/com/github/chenzm77/goods/domain/product/model/vo/GroupBuyTeamBrief.java
```

字段：

```java
private Long teamId;
private Long activityId;
private Long skuId;
private Long leaderUserId;
private Integer targetCount;
private Integer lockedCount;
private Integer paidCount;
private Integer remainingCount;
private String status;
private Long expireTime;
```

### 4.3 ACL 接口最终形态

```java
public interface GroupBuyShopDetailProvider {

    GroupBuyShopDetail queryShopDetail(Long activityId);
}
```

如果保留旧接口名，则改为：

```java
public interface GroupBuyActivityStatsProvider {

    GroupBuyShopDetail queryShopDetail(Long activityId);
}
```

---

## 5. goods-api DTO 改造

### 5.1 ActivityStatsDTO 字段调整

当前：

```java
private Integer joinedCount;
private Integer groupCount;
private Integer successGroupCount;
private Integer remainingSlots;
```

建议调整为与 groupbuy-service 语义一致：

```java
private Integer successTeamCount;
private Integer activeTeamCount;
private Integer successMemberCount;
private Integer joinedMemberCount;
```

最终：

```java
public class ActivityStatsDTO implements Serializable {
    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer activeTeamCount;
    private Integer successMemberCount;
    private Integer joinedMemberCount;
}
```

### 5.2 新增 GroupTeamDTO 或 WaitingTeamDTO

商品详情页如果要展示 top10 在拼 team，goods-api 需要新增 DTO。

建议新增：

```text
group-buy-market-goods-api/src/main/java/com/github/chenzm77/goods/api/dto/WaitingTeamDTO.java
```

字段：

```java
private Long teamId;
private Long activityId;
private Long skuId;
private Long leaderUserId;
private Integer targetCount;
private Integer lockedCount;
private Integer paidCount;
private Integer remainingCount;
private String status;
private Long expireTime;
```

### 5.3 ProductDetailDTO 增加 topWaitingTeams

新增：

```java
private List<WaitingTeamDTO> topWaitingTeams;
```

最终商品详情包含：

```text
SPU 基础信息
规格信息
SKU 列表
活动基础信息
活动动态统计
Top10 在拼 team
```

---

## 6. infrastructure ACL 实现

### 6.1 pom 依赖

`group-buy-market-goods-infrastructure/pom.xml` 增加：

```xml
<dependency>
    <groupId>com.github.chenzm77</groupId>
    <artifactId>group-buy-market-groupbuy-api</artifactId>
    <version>${project.version}</version>
</dependency>
```

如果父 POM 没有 dependencyManagement，需要同步补。

### 6.2 实现类改造

当前：

```java
GroupBuyActivityStatsProviderImpl
```

改为正式 Dubbo 调用：

```java
@Component
public class GroupBuyShopDetailProviderImpl implements GroupBuyShopDetailProvider {

    @DubboReference(version = "1.0.0", check = false)
    private IGroupBuyService groupBuyService;

    @Override
    public GroupBuyShopDetail queryShopDetail(Long activityId) {
        if (activityId == null) {
            return null;
        }
        ShopDetailGroupResponseDTO response = groupBuyService.serveForShopDetail(
                ShopDetailGroupRequestDTO.builder().activityId(activityId).build()
        );
        return toDomain(response);
    }

    private GroupBuyShopDetail toDomain(ShopDetailGroupResponseDTO response) {
        if (response == null) {
            return null;
        }
        return GroupBuyShopDetail.builder()
                .activityId(response.getActivityId())
                .spuId(response.getSpuId())
                .successTeamCount(response.getSuccessTeamCount())
                .activeTeamCount(response.getActiveTeamCount())
                .successMemberCount(response.getSuccessMemberCount())
                .joinedMemberCount(response.getJoinedMemberCount())
                .topWaitingTeams(toDomainTeams(response.getTopWaitingTeams()))
                .build();
    }
}
```

### 6.3 异常处理

如果 groupbuy-service 不可用：

```text
商品详情页不应该整体失败。
```

建议：

```text
1. 记录 warn 日志。
2. 返回 null。
3. ProductDetailDTO 中 activityStats/topWaitingTeams 为空。
```

原因：

```text
商品详情基础信息比拼团动态信息更核心。
拼团动态数据允许降级。
```

但如果你希望严格失败，也可以抛 AppException。当前建议降级。

---

## 7. GoodsApplicationService 改造

### 7.1 注入新 ACL

```java
@Resource
private GroupBuyShopDetailProvider groupBuyShopDetailProvider;
```

删除旧的：

```java
GroupBuyActivityStatsProvider
```

### 7.2 查询商品详情

当前逻辑：

```java
Spu spu = productDomainService.getProductDetail(spuId);
Activity activity = activityDomainService.getCurrentActivity(spuId);
return toDetailDTO(spu, activity);
```

建议改为：

```java
Spu spu = productDomainService.getProductDetail(spuId);
Activity activity = activityDomainService.getCurrentActivity(spuId);
GroupBuyShopDetail groupBuyDetail = activity == null ? null : groupBuyShopDetailProvider.queryShopDetail(activity.getId());
return toDetailDTO(spu, activity, groupBuyDetail);
```

### 7.3 DTO 转换

`toDetailDTO` 改为：

```java
private ProductDetailDTO toDetailDTO(Spu spu, Activity activity, GroupBuyShopDetail groupBuyDetail)
```

构建：

```java
.activityStats(toActivityStatsDTO(groupBuyDetail))
.topWaitingTeams(toWaitingTeamDTOs(groupBuyDetail == null ? null : groupBuyDetail.getTopWaitingTeams()))
```

### 7.4 删除 Map 转换

删除当前：

```java
Map<String, Object> statsMap = groupBuyActivityStatsProvider.queryActivityStats(activity.getId());
```

以及：

```java
toInt(statsMap.get(...))
```

不再使用 Map。

---

## 8. 是否放 domain service

本次不建议让 `ProductDomainService` 调 groupbuy。

原因：

```text
1. 商品详情聚合拼团动态数据是应用层编排，不是商品领域内部规则。
2. groupbuy 动态统计是外部服务读模型。
3. 由 GoodsApplicationService 调 ACL 更清晰。
```

最终结构：

```text
GoodsApplicationService
  → ProductDomainService 查询商品聚合
  → ActivityDomainService 查询本地活动基础信息
  → GroupBuyShopDetailProvider 查询拼团动态信息
  → 组装 ProductDetailDTO
```

---

## 9. 长期边界

当前阶段 goods-service 临时聚合 groupbuy 详情数据。

长期 Gateway/BFF 完成后，建议迁移为：

```text
Gateway/BFF
  → goods-service.queryProductDetail
  → groupbuy-service.serveForShopDetail
  → 聚合最终 HTTP 商品详情响应
```

届时 goods-service 可以删除对 groupbuy-service 的依赖。

---

## 10. 推荐落地顺序

### P0：类型收口

```text
1. 新增 GroupBuyShopDetail / GroupBuyTeamBrief domain VO。
2. ACL 返回值从 Map 改为 GroupBuyShopDetail。
3. ActivityStatsDTO 字段改为 successTeamCount / activeTeamCount / successMemberCount / joinedMemberCount。
4. ProductDetailDTO 增加 topWaitingTeams。
```

### P0：RPC 接入

```text
1. goods-infrastructure 引入 groupbuy-api。
2. GroupBuyShopDetailProviderImpl 通过 DubboReference 调 serveForShopDetail。
3. 将 ShopDetailGroupResponseDTO 转成 GroupBuyShopDetail。
```

### P0：商品详情应用层编排

```text
1. GoodsApplicationService 查询 activity 后调用 groupBuyShopDetailProvider。
2. toDetailDTO 接收 groupBuyDetail。
3. 删除 Map 逻辑和 toInt 辅助转换。
```

### P1：降级策略

```text
1. groupbuy RPC 失败时记录 warn。
2. 商品基础详情正常返回。
3. activityStats/topWaitingTeams 返回 null 或空集合。
```

---

## 11. 验收标准

完成后应满足：

```text
1. goods-domain 不依赖 groupbuy-api。
2. goods-infrastructure 负责调用 IGroupBuyService。
3. goods-infrastructure 负责 ShopDetailGroupResponseDTO → GroupBuyShopDetail 转换。
4. GroupBuyActivityStatsProvider 不再返回 Map。
5. GoodsApplicationService 不再解析 Map。
6. ProductDetailDTO 能返回 activityStats 和 topWaitingTeams。
7. groupbuy-service 不可用时，商品基础详情可以降级返回。
```

---

## 12. 最终结论

goods-service 连通 groupbuy-service 时，不能把 `ShopDetailGroupResponseDTO` 直接传进 domain 层。

最终应采用：

```text
goods-domain 定义 ACL 接口和本服务内部 VO
goods-infrastructure 调 groupbuy RPC 并转换 DTO
goods-application 编排商品、活动、拼团动态数据
goods-api 输出 ProductDetailDTO
```

这既能完善商品详情页，也能保持 DDD 分层和防腐层边界清晰。
