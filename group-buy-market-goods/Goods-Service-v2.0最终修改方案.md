# Goods Service v2.0 最终修改方案

## 1. v2.0 总目标

本次 v2.0 不再是小修小补，而是一次商品服务结构升级。

核心目标：

```text
1. 引入 SPU 自定义规格模型。
2. 保留 sku.specJson，作为 SKU 规格组合快照。
3. 新增 SpecKey / SpecValue，支持前端规格选择。
4. 支持规格值图片和 SKU 图片。
5. 补齐 MyBatis 配置和 mapper.xml。
6. 统一异常处理。
7. 搜索 pageSize 配置化。
8. 商品详情短期可聚合拼团活动统计，长期交给 Gateway/BFF。
```

---

## 2. 最终 SKU 规格模型

不做淘宝那种类目规格模板。

本项目采用：

```text
每个 SPU 自定义规格维度和规格值。
```

模型：

```text
SPU
  - 商品主体信息

SpecKey
  - SPU 自定义规格维度
  - 例如：颜色分类、尺码、套餐类型、香味

SpecValue
  - 某个规格维度下的规格值
  - 例如：黑色、白色、M、L、樱花香 5kg

SKU
  - 具体可售卖单元
  - 保存价格、图片、状态、specJson
```

关键结论：

```text
不要将 specJson 改为 skuName。
sku.specJson 必须保留。
```

---

## 3. SKU 图片策略

采用两层图片：

```text
SpecValue.image：规格值图片
Sku.image：SKU 最终图片
```

### 3.1 SpecValue.image

用于规格选择和切图。

例如：

```text
颜色分类
  - 黑色：black.png
  - 白色：white.png
```

不限制只有颜色能配图。

任何规格值都可以配图，例如：

```text
套餐类型
香味
款式
版本
```

### 3.2 Sku.image

表示具体 SKU 的最终展示图。

如果 `sku.image` 为空，则可以兜底使用规格值图片。

展示优先级：

```text
sku.image > selected specValue.image > spu.mainImage
```

---

## 4. 数据库改造

### 4.1 保留 sku.spec_json

`sku.spec_json` 表示 SKU 规格组合快照。

示例：

```json
[
  {"keyId":1,"keyName":"颜色分类","valueId":11,"valueName":"黑色"},
  {"keyId":2,"keyName":"尺码","valueId":21,"valueName":"M"}
]
```

### 4.2 新增 spu_spec_key

```sql
CREATE TABLE spu_spec_key (
    id BIGINT PRIMARY KEY,
    spu_id BIGINT NOT NULL,
    spec_name VARCHAR(64) NOT NULL,
    image_enabled TINYINT DEFAULT 0,
    sort_order INT DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
```

说明：

```text
image_enabled 表示该规格维度下的规格值是否建议配置图片。
```

### 4.3 新增 spu_spec_value

```sql
CREATE TABLE spu_spec_value (
    id BIGINT PRIMARY KEY,
    spu_id BIGINT NOT NULL,
    spec_key_id BIGINT NOT NULL,
    spec_value VARCHAR(128) NOT NULL,
    image VARCHAR(512) DEFAULT NULL,
    sort_order INT DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
```

## 5. API DTO 改造

### 5.1 新增 SpecKeyDTO

```java
public class SpecKeyDTO implements Serializable {
    private Long specKeyId;
    private String specName;
    private Boolean imageEnabled;
    private Integer sortOrder;
    private List<SpecValueDTO> values;
}
```

### 5.2 新增 SpecValueDTO

```java
public class SpecValueDTO implements Serializable {
    private Long specValueId;
    private String specValue;
    private String image;
    private Integer sortOrder;
}
```

### 5.3 修改 ProductDetailDTO

新增：

```java
private List<SpecKeyDTO> specKeys;
private ActivityStatsDTO activityStats;
```

最终结构：

```java
public class ProductDetailDTO implements Serializable {
    private Long spuId;
    private String spuName;
    private String description;
    private String mainImage;
    private List<String> images;
    private List<String> tags;
    private Long sales;
    private Integer status;
    private List<SpecKeyDTO> specKeys;
    private List<SkuDTO> skus;
    private ActivityDTO activity;
    private ActivityStatsDTO activityStats;
}
```

### 5.4 SkuDTO 保留 specJson

```java
public class SkuDTO implements Serializable {
    private Long skuId;
    private String specJson;
    private Long price;
    private String image;
    private Integer status;
}
```

### 5.5 SkuCommandDTO 保留 specJson

```java
public class SkuCommandDTO implements Serializable {
    private Long skuId;
    private Long spuId;
    private String specJson;
    private Long price;
    private String image;
    private Integer status;
}
```

### 5.6 新增 ActivityStatsDTO

```java
public class ActivityStatsDTO implements Serializable {
    private Long activityId;
    private Long spuId;
    private Integer joinedCount;
    private Integer groupCount;
    private Integer successGroupCount;
    private Integer remainingSlots;
}
```

---

## 6. Domain 模型改造

新增：

```text
group-buy-market-goods-domain/src/main/java/com/github/chenzm77/goods/domain/product/model/entity/SpecKey.java
group-buy-market-goods-domain/src/main/java/com/github/chenzm77/goods/domain/product/model/entity/SpecValue.java
```

### 6.1 SpecKey

字段：

```java
private Long id;
private Long spuId;
private String specName;
private Boolean imageEnabled;
private Integer sortOrder;
private List<SpecValue> values;
```

### 6.2 SpecValue

字段：

```java
private Long id;
private Long spuId;
private Long specKeyId;
private String specValue;
private String image;
private Integer sortOrder;
```

### 6.3 Spu 聚合增加规格信息

`Spu` 增加：

```java
private List<SpecKey> specKeys;
```

商品详情查询时返回：

```text
SPU 基础信息 + SKU 列表 + SpecKey/SpecValue 列表
```

---

## 7. Repository / Mapper 改造

### 7.1 ProductRepository

增加规格查询能力：

```java
List<SpecKey> querySpecKeysBySpuId(Long spuId);
```

或直接在：

```java
Spu getProductDetail(Long spuId);
```

中组装：

```text
spu + skus + specKeys + specValues
```

建议 v2.0 直接在 `getProductDetail` 中组装完整聚合。

### 7.2 新增 Mapper

```text
SpecKeyMapper
SpecValueMapper
```

### 7.3 新增 PO

```text
SpecKeyPO
SpecValuePO
```

### 7.4 MyBatis XML

新增：

```text
mybatis/mapper/SpecKeyMapper.xml
mybatis/mapper/SpecValueMapper.xml
```

同时补齐已有：

```text
SpuMapper.xml
SkuMapper.xml
ActivityMapper.xml
ActivityItemMapper.xml
```

---

## 8. 商品创建 / SKU 创建流程

### 8.1 创建 SPU

后台页面：

```text
填写 SPU 基础信息
填写 SpecKey 列表
填写每个 SpecKey 下的 SpecValue 列表
可为 SpecValue 配置 image
```

后端保存：

```text
spu
spu_spec_key
spu_spec_value
```

### 8.2 创建 SKU

后台页面：

```text
选择 SPU
加载 SpecKey / SpecValue
选择一个规格组合
填写价格、图片、状态
生成 specJson
保存 SKU
```

后端校验：

```text
1. specJson 中 keyId 必须属于该 SPU。
2. valueId 必须属于对应 keyId。
3. 多规格商品必须覆盖所有 SpecKey。
4. 同一个 SPU 下不能存在重复规格组合。
5. price 必须合法。
6. image 为空时可兜底使用 SpecValue.image 或 Spu.mainImage。
```

---

## 9. 商品详情返回逻辑

`GoodsApplicationService#queryProductDetail` 返回：

```text
SPU 基础信息
SKU 列表
SpecKey / SpecValue 列表
活动基础信息
活动统计信息，可选
```

前端使用：

```text
specKeys 渲染规格选择器
skus 匹配最终 skuId
sku.image / specValue.image / spu.mainImage 切图
```

下单时只提交：

```text
skuId
activityId，可选
quantity
```

后端不能信任前端价格和规格。

---

## 10. 商品详情聚合拼团统计

### v2.0 短期方案

商品服务可以临时代劳，新增 ACL：

```text
GroupBuyActivityStatsProvider
```

用于查询拼团服务的活动统计。

`ProductDetailDTO` 返回：

```java
private ActivityStatsDTO activityStats;
```

### 长期方案

等 Gateway/BFF 完成后迁移：

```text
Gateway/BFF 聚合商品服务 + 拼团服务
```

商品服务回归：

```text
商品 + 活动基础配置
```

---

## 11. 搜索 pageSize 配置化

当前 `SpuIndexRepositoryImpl` 中写死：

```java
private static final int PAGE_SIZE = 20;
```

改为配置：

```yaml
goods:
  search:
    page-size: 20
```

新增：

```text
GoodsSearchProperties
```

`SpuIndexRepositoryImpl` 注入配置使用。

---

## 12. 异常处理统一

### 12.1 保持现有 AppException 机制

不修改 `AppException` 构造方法。

统一使用当前机制：

```java
new AppException(code, message)
```

当前 `AppException` 保持：

```java
public AppException(String code, String message) {
    super(message);
    this.code = code;
}
```

### 12.2 ResponseCode 增加

```java
ES_INDEX_SAVE_ERROR("510", "商品索引同步失败"),
ES_INDEX_DELETE_ERROR("511", "商品索引删除失败"),
ES_INDEX_QUERY_ERROR("512", "商品索引查询失败"),
MQ_EVENT_PUBLISH_ERROR("520", "领域事件发布失败"),
MQ_EVENT_TOPIC_NOT_FOUND("521", "领域事件Topic未配置"),
SPEC_KEY_NOT_FOUND("600", "规格维度不存在"),
SPEC_VALUE_NOT_FOUND("601", "规格值不存在"),
SKU_SPEC_INVALID("602", "SKU规格组合非法"),
SKU_SPEC_DUPLICATED("603", "SKU规格组合重复");
```

### 12.3 替换 RuntimeException

`SpuIndexRepositoryImpl`：

```text
RuntimeException → AppException
```

示例：

```java
throw new AppException(ResponseCode.ES_INDEX_QUERY_ERROR.getCode(), ResponseCode.ES_INDEX_QUERY_ERROR.getInfo());
```

`RocketMqDomainEventPublisher`：

```text
IllegalArgumentException → AppException
MQ 发送异常 → MQ_EVENT_PUBLISH_ERROR
```

---

## 13. MyBatis / application 配置补齐

新增：

```text
group-buy-market-goods-app/src/main/resources/application-dev.yml
group-buy-market-goods-app/src/main/resources/mybatis/config/mybatis-config.xml
group-buy-market-goods-app/src/main/resources/mybatis/mapper/*.xml
```

至少包含：

```text
SpuMapper.xml
SkuMapper.xml
ActivityMapper.xml
ActivityItemMapper.xml
SpecKeyMapper.xml
SpecValueMapper.xml
```

`application-dev.yml` 至少配置：

```yaml
spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/group_buy_market?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=utf8
    username: root
    password: root
    driver-class-name: com.mysql.cj.jdbc.Driver

mybatis:
  mapper-locations: classpath:/mybatis/mapper/*.xml
  config-location: classpath:/mybatis/config/mybatis-config.xml

dubbo:
  application:
    name: group-buy-market-goods
  registry:
    address: zookeeper://127.0.0.1:2181
  protocol:
    name: dubbo
    port: 20893
  scan:
    base-packages: com.github.chenzm77.goods.trigger.rpc

goods:
  search:
    page-size: 20
```

---

## 14. 索引模型保持不变

商品 ES 索引模型保持原样。

继续保留当前字段：

```text
spuName
tags
minPrice
activityMinPrice
sortPrice
sales
activityStatus
```

v2.0 不将 `specKeys/specValues` 引入 ES 索引。

规格模型只用于商品详情页规格选择、SKU 创建校验和下单时定位 SKU，不参与当前搜索索引设计。

---

## 15. 推荐落地顺序

### P0：补齐可运行硬伤

```text
1. application-dev.yml
2. mybatis-config.xml
3. Spu/Sku/Activity/ActivityItem mapper.xml
4. SpecKey/SpecValue 表、PO、Mapper、mapper.xml
```

### P0：引入规格模型

```text
1. SpecKey / SpecValue domain model
2. SpecKeyDTO / SpecValueDTO
3. ProductDetailDTO 增加 specKeys
4. Spu 聚合增加 specKeys
5. ProductRepositoryImpl 查询并组装规格信息
```

### P0：SKU 创建校验

```text
1. 校验 specJson 属于当前 SPU
2. 校验覆盖所有 SpecKey
3. 校验规格组合不重复
4. image 为空时做图片兜底
```

### P1：异常治理

```text
1. 保持 AppException(code, message) 机制不变
2. ES/MQ/规格错误码
3. RuntimeException / IllegalArgumentException 替换为 AppException(code, message)
```

### P1：pageSize 配置化

```text
1. goods.search.page-size
2. GoodsSearchProperties
3. SpuIndexRepositoryImpl 使用配置
```

### P2：商品详情活动统计

```text
1. ActivityStatsDTO
2. GroupBuyActivityStatsProvider
3. ProductDetailDTO 补 activityStats
```

---

## 16. 验收标准

完成后应满足：

```text
1. sku.specJson 保留。
2. 不新增 skuName 取代 specJson。
3. 商品详情返回 specKeys + skus。
4. SpecKey 支持 imageEnabled。
5. SpecValue 支持 image。
6. SKU 支持 image，展示优先级为 sku.image > specValue.image > spu.mainImage。
7. SKU 创建时校验规格组合合法性和唯一性。
8. MyBatis 配置和所有 mapper.xml 补齐。
9. ES/MQ 异常统一转 AppException。
10. 搜索 pageSize 不再写死。
11. 商品服务能编译通过。
```

---

## 17. 最终结论

Goods Service v2.0 最终采用：

```text
SPU 自定义规格模型 + SKU specJson 组合快照
```

不做淘宝级类目规格模板，但保留真实电商 SKU 的核心能力：

```text
规格维度
规格值
规格值图片
SKU 组合
SKU 图片
前端规格选择
后端 skuId 下单
```

这是当前项目复杂度和真实电商建模之间最合适的折中方案。
