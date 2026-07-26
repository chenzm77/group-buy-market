# 商品服务 SKU 规格模型设计建议

## 1. 结论先行

上一版里直接建议把 `specJson` 改成 `skuName`，这个判断过于简单。

结合电商平台真实商品模型来看，SKU 不应该只有一个 `skuName`。

更合理的结论是：

```text
1. 当前 specJson 的方向是对的，它是在表达 SKU 规格组合。
2. 但 specJson 单独一个字符串不够规范，后续会影响前端渲染、规格选择、图片关联和库存/价格展示。
3. 淘宝类平台的 SKU 本质是“规格维度 + 规格值 + SKU 组合”的模型。
4. 本项目可以借鉴淘宝模型，但不建议完全 copy 淘宝复杂体系。
5. v2.0 建议保留 specJson，同时补充结构化规格模型，逐步从简单 JSON 演进到标准 SKU 规格表。
```

---

## 2. 淘宝类平台 SKU 大致怎么实现

淘宝这类平台一般不是简单维护一个 `skuName`。

它们的商品结构通常是：

```text
SPU：商品
  ├── 规格维度：颜色、尺码、套餐、版本、容量
  ├── 规格值：黑色、白色、M、L、256G、512G
  └── SKU：规格值组合后的可售卖单元
```

例如一件衣服：

```text
SPU：某款 T 恤
规格维度：颜色、尺码
颜色：黑色、白色
尺码：M、L、XL
```

实际 SKU 是：

```text
黑色 + M
黑色 + L
黑色 + XL
白色 + M
白色 + L
白色 + XL
```

每个 SKU 可以有自己的：

```text
skuId
价格
库存
图片
状态
商家编码
条形码
```

---

## 3. 规格维度和规格值

淘宝类平台通常会有类似结构：

### 3.1 规格维度

```text
颜色分类
尺码
套餐类型
容量
香味
版本
```

这些叫规格维度，也可以叫：

```text
spec key
spec name
property name
销售属性名
```

### 3.2 规格值

```text
黑色
白色
M
L
256G
标准套餐
樱花香
```

这些叫规格值，也可以叫：

```text
spec value
property value
销售属性值
```

### 3.3 SKU 规格组合

一个 SKU 是多个规格值的组合：

```json
{
  "颜色分类": "黑色",
  "尺码": "M"
}
```

或者更规范一点：

```json
[
  {"specName":"颜色分类","specValue":"黑色"},
  {"specName":"尺码","specValue":"M"}
]
```

---

## 4. 图片为什么常和颜色关联

你的观察是对的。

很多电商商品图片不是和整个 SKU 绑定，而是和某一个规格维度绑定。

最常见的是：

```text
颜色分类 → 图片
```

例如：

```text
黑色 → 黑色商品图
白色 → 白色商品图
蓝色 → 蓝色商品图
```

但价格和库存通常绑定到完整 SKU：

```text
黑色 + M → 价格 99，库存 100
黑色 + L → 价格 99，库存 80
白色 + M → 价格 109，库存 50
```

所以真实模型通常是：

```text
规格值可以有图片
SKU 也可以有图片
```

实际平台会优先展示颜色规格值图片，然后用户选择完整 SKU 后，再确定最终价格、库存和购买按钮状态。

---

## 5. 淘宝为什么要有规格模板

淘宝这种平台商品类目极其复杂，所以会有类目属性体系。

大致是：

```text
类目：服装
  销售属性：颜色分类、尺码

类目：手机
  销售属性：颜色、存储容量、版本

类目：显示器
  销售属性：颜色分类、套餐类型

类目：洗衣液
  销售属性：香味、净含量、套装规格
```

但商家实际填写时不一定严格。

比如洗衣液：

```text
香味 = 薰衣草香 3kg
香味 = 樱花香 5kg
```

这其实把：

```text
香味 + 规格容量
```

混在一个规格值里了。

平台允许这种情况，是因为：

```text
1. 商家运营灵活性优先。
2. 平台不能对所有商品强约束。
3. 前端只需要能渲染规格选择。
4. 下单最终只依赖 skuId。
```

所以 SKU 系统的本质不是保证规格语义绝对标准，而是保证：

```text
用户能选规格
系统能定位唯一 skuId
价格库存能绑定 skuId
订单能记录 sku 快照
```

---

## 6. 淘宝类 SKU 模型核心表设计

一个典型简化模型如下。

### 6.1 SPU 表

```text
商品主体
```

字段：

```text
spu_id
spu_name
description
main_image
images
tags
status
sales
```

### 6.2 规格维度表

```text
spu_spec_key
```

字段：

```text
id
spu_id
spec_name
sort_order
```

示例：

```text
1, spuId=1001, spec_name=颜色分类
2, spuId=1001, spec_name=尺码
```

### 6.3 规格值表

```text
spu_spec_value
```

字段：

```text
id
spu_id
spec_key_id
spec_value
image
sort_order
```

示例：

```text
1, spec_key_id=1, spec_value=黑色, image=black.png
2, spec_key_id=1, spec_value=白色, image=white.png
3, spec_key_id=2, spec_value=M
4, spec_key_id=2, spec_value=L
```

### 6.4 SKU 表

```text
sku
```

字段：

```text
sku_id
spu_id
price
image
status
spec_json
```

其中 `spec_json` 保存这个 SKU 的规格组合快照：

```json
[
  {"keyId":1,"keyName":"颜色分类","valueId":1,"valueName":"黑色"},
  {"keyId":2,"keyName":"尺码","valueId":3,"valueName":"M"}
]
```

### 6.5 SKU 与规格值关系表，可选

```text
sku_spec_value
```

字段：

```text
sku_id
spec_key_id
spec_value_id
```

这个表用于规范查询和校验。

如果项目简化，可以先不做这张表，只用 `sku.spec_json`。

---

## 7. 你的项目能不能完全 copy 淘宝 SKU 配置

不建议完全 copy。

原因：

```text
1. 淘宝有庞大的类目属性体系，本项目没有必要。
2. 淘宝要支持海量行业、商家和运营场景，模型非常复杂。
3. 你的项目重点是拼团交易链路，不是商家商品管理平台。
4. 完全 copy 会导致表、接口、前端配置复杂度暴涨。
```

但可以 copy 它的核心思想：

```text
SPU 表示商品
规格维度和值用于前端选择
SKU 表示最终可售卖单元
下单只依赖 skuId
订单保存 SKU 规格快照
```

---

## 8. 本项目推荐的 SKU 模型

### 8.1 v2.0 推荐方案

建议采用“中等复杂度”的 SKU 模型：

```text
保留 sku.specJson
新增 SPU 规格维度和值结构
不强制接入类目规格模板
不做复杂行业模板
```

也就是说：

```text
商家/后台可以自定义规格维度
每个 SPU 自己维护规格维度和值
每个 SKU 保存规格组合 specJson
前端根据 specKeys + skus 渲染规格选择器
```

---

## 9. ProductDetailDTO 建议结构

商品详情接口建议返回：

```java
public class ProductDetailDTO {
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

### 9.1 SpecKeyDTO

```java
public class SpecKeyDTO {
    private Long specKeyId;
    private String specName;
    private Integer sortOrder;
    private List<SpecValueDTO> values;
}
```

### 9.2 SpecValueDTO

```java
public class SpecValueDTO {
    private Long specValueId;
    private String specValue;
    private String image;
    private Integer sortOrder;
}
```

### 9.3 SkuDTO

```java
public class SkuDTO {
    private Long skuId;
    private Long price;
    private String image;
    private Integer status;
    private String specJson;
}
```

`specJson` 示例：

```json
[
  {"keyId":1,"keyName":"颜色分类","valueId":11,"valueName":"黑色"},
  {"keyId":2,"keyName":"尺码","valueId":21,"valueName":"M"}
]
```

---

## 10. 前端如何使用这套模型

前端拿到：

```text
specKeys
skus
```

然后渲染：

```text
颜色分类：黑色、白色
尺码：M、L、XL
```

用户选择：

```text
颜色分类=黑色
尺码=M
```

前端根据选择结果匹配 `skus` 中的 `specJson`，找到唯一：

```text
skuId
price
image
status
```

下单时只提交：

```text
skuId
activityId，可选
quantity
```

后端根据 `skuId` 查询 SKU，不能信任前端传价格和规格。

---

## 11. 订单需要保存 SKU 快照

SKU 规格可能后续被商家修改。

因此创建订单时应该保存快照：

```text
spuId
spuName
skuId
skuSpecJson
skuImage
price
```

这样即使商品规格后来变了，历史订单仍然能正确展示当时购买的商品信息。

---

## 12. 数据库改造建议

### 12.1 保留 sku.spec_json

不建议删。

当前它是 SKU 规格组合快照，方向是对的。

### 12.2 新增规格维度表

```sql
CREATE TABLE spu_spec_key (
    id BIGINT PRIMARY KEY,
    spu_id BIGINT NOT NULL,
    spec_name VARCHAR(64) NOT NULL,
    sort_order INT DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
```

### 12.3 新增规格值表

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

### 12.4 可选新增 SKU 规格关系表

```sql
CREATE TABLE sku_spec_value (
    sku_id BIGINT NOT NULL,
    spec_key_id BIGINT NOT NULL,
    spec_value_id BIGINT NOT NULL,
    PRIMARY KEY (sku_id, spec_key_id)
);
```

v2.0 可以暂时不做这张表。

---

## 13. 后端校验建议

创建/更新商品时需要校验：

```text
1. specKeys 不能为空，除非商品只有一个默认 SKU。
2. 每个 SKU 的 specJson 必须覆盖所有规格维度。
3. 同一个 SPU 下不能存在重复规格组合。
4. SKU 的 specJson 中 valueId 必须属于该 SPU。
5. SKU 价格必须合法。
6. SKU 至少有一个可售状态。
```

如果只有单规格商品，可以创建默认规格：

```text
规格维度：默认
规格值：默认
```

或者允许 `specKeys` 为空，SKU 的 `specJson` 为空数组。

建议本项目先采用：

```text
允许单 SKU 商品 specJson 为空数组
多 SKU 商品必须维护 specKeys 和 specJson
```

---

## 14. 本项目改造成本评估

### 14.1 如果只保留当前 specJson

成本最低。

优点：

```text
改动小
能支持简单规格组合
```

缺点：

```text
前端很难知道有哪些规格维度和值
规格值图片不好维护
后台配置体验差
校验重复 SKU 困难
```

### 14.2 如果新增 specKey/specValue

成本中等。

优点：

```text
接近真实电商模型
前端规格选择好做
图片可以绑定规格值
后端可以校验 SKU 组合
```

缺点：

```text
需要新增表、DTO、Repository、Mapper、Domain Model
商品创建/更新接口复杂度上升
```

### 14.3 如果完全 copy 淘宝类目规格模板

成本高，不建议。

需要：

```text
类目表
属性模板表
属性值模板表
销售属性/关键属性/普通属性区分
商家自定义属性
后台类目管理
复杂校验规则
```

这会偏离当前项目主线。

---

## 15. 推荐落地路线

### v2.0

```text
1. 保留 sku.specJson，不改成 skuName。
2. 新增 SpecKeyDTO / SpecValueDTO。
3. ProductDetailDTO 增加 specKeys。
4. domain 增加 SpecKey / SpecValue 模型。
5. infrastructure 增加 spu_spec_key / spu_spec_value 表和 mapper。
6. 商品详情返回 specKeys + skus。
7. SKU 仍然通过 specJson 表达规格组合。
```

### v2.1

```text
1. 商品创建/更新接口支持规格维度和值。
2. 后端校验 SKU 组合完整性和唯一性。
3. 支持规格值图片。
4. 支持单 SKU 商品简化处理。
```

### v3.0，可选

```text
1. 增加类目。
2. 增加类目规格模板。
3. 支持不同类目默认规格维度。
4. 支持商家自定义规格。
```

---

## 16. 对上一版 v2.0 修改意见的修正

上一版中提出：

```text
specJson → skuName
```

现在修正为：

```text
不要把 specJson 改成 skuName。
```

正确方案是：

```text
sku.specJson 继续保留，用于表达 SKU 规格组合快照。
新增 specKeys/specValues，用于表达 SPU 可选规格维度和值。
```

如果需要给前端展示 SKU 名称，可以由前端或后端根据 `specJson` 拼接：

```text
黑色 / M
白色 / L
樱花香 5kg
```

不需要单独维护 `skuName`。

---

## 17. 最终建议

本项目不要完全 copy 淘宝 SKU 系统，但应该借鉴它的核心模型。

最终推荐：

```text
SPU：商品主体
SpecKey：规格维度，例如颜色分类、尺码
SpecValue：规格值，例如黑色、M
SKU：具体可售卖单元，保存规格组合 specJson、价格、图片、状态
```

这样既能支持真实电商的规格选择，又不会把项目复杂度拉到淘宝级别。

当前 `specJson` 不应该删除，它是正确方向，只是需要配合结构化的 `specKeys/specValues` 才完整。
