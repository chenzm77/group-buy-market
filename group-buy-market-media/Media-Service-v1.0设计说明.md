# Media Service v1.0 设计说明

## 上下文职责

Media 拥有媒体资产和上传规则的主权，负责：

- 根据用途校验文件名、MIME 和声明大小；
- 生成不可由客户端指定的 `assetId` 与 OSS `objectKey`；
- 签发短期 OSS PUT 预签名 URL；
- 上传后读取 OSS 元数据，确认资产有效；
- 管理资产归属、状态、查询和删除；
- 生成公共资源的稳定 OSS URL；
- 为私有资源签发短期 GET 预签名 URL。

前端只负责选择文件并把文件字节直传 OSS。公共资源确认后返回 `assetId + publicUrl`；私有资源确认后只返回 `assetId`，临时下载 URL 不持久化。

## 上传流程

```text
前端 → Media.createUpload
     → 校验用途、MIME、大小
     → 保存 MediaAsset(PENDING)
     → 返回 assetId + PUT 预签名 URL + 过期时间

前端 → OSS PUT 直传文件

前端 → Media.confirmUpload(assetId)
     → HEAD OSS Object
     → 核对大小与 Content-Type
     → MediaAsset: PENDING → ACTIVE
     → 公共资源返回稳定 URL，私有资源 publicUrl 为 null
```

私有资源读取流程：

```text
业务上下文校验业务权限
     → Media.createDownloadUrl(assetId)
     → 校验资产所有者、PRIVATE、ACTIVE
     → 返回默认 5 分钟有效的 GET 预签名 URL
     → 前端直接从 OSS 下载
```

## 领域模型

`MediaAsset` 是聚合根：

```text
PENDING → ACTIVE → DELETED
    └────────────→ DELETED
```

核心不变量：

- 资产只能由所有者操作；
- 资源用途决定创建时的存储安全域，后续所有 OSS 操作按安全域路由；
- objectKey 只能由 Media 生成；
- OSS 实际大小和 Content-Type 必须与上传申请一致；
- 同一资产通过 version 乐观锁防止并发覆盖。

当前用途规则：

| usage | 安全域 | 支持类型 | 最大大小 |
|---|---|---|---:|
| `AVATAR` | PUBLIC | JPEG / PNG / WebP | 5 MB |
| `PRODUCT_IMAGE` | PUBLIC | JPEG / PNG / WebP | 10 MB |
| `REFUND_EVIDENCE` | PRIVATE | JPEG / PNG / WebP | 10 MB |

## RPC 契约

`IMediaService` 提供：

- `createUpload`：申请上传；
- `confirmUpload`：确认 OSS 上传并激活资产，返回 assetId 和公共资源 URL；
- `createDownloadUrl`：为当前用户拥有的 ACTIVE 私有资产签发短期 GET URL；
- `deleteAsset`：软删除资产并删除 OSS Object。

用户身份从网关注入的 Dubbo attachment `x-gbm-user-id` 获取。

## 部署配置

执行 `docs/sql/v1.0/V100__media_asset.sql` 后，在本机配置 RAM 凭证：

```text
ALIYUN_OSS_ACCESS_KEY_ID
ALIYUN_OSS_ACCESS_KEY_SECRET
```

当前存储参数已提供默认值：

```text
region: cn-beijing
endpoint: https://oss-cn-beijing.aliyuncs.com
publicBucket: gbm-media-public
privateBucket: gbm-media-private
publicBaseUrl: https://gbm-media-public.oss-cn-beijing.aliyuncs.com
```

数据库参数仍可通过 `MEDIA_DB_URL`、`MEDIA_DB_USERNAME`、`MEDIA_DB_PASSWORD` 覆盖。

OSS 使用 V4 签名，上传 URL 默认有效 10 分钟，私有下载 URL 默认有效 5 分钟。

## 第一版边界

- 已完成六模块、领域规则、MyBatis、OSS 适配、Dubbo 入口和 SQL；
- 当前确认阶段只校验 OSS 元数据，尚未做图片内容嗅探、病毒扫描和尺寸裁剪；
- 业务上下文继续使用现有 URL 字段，本版本不改造 User、Goods、Search；
- 当前私有资源下载只允许资产所有者；客服、商家等委托访问需由业务上下文后续扩展授权契约；
- 尚未增加 PENDING 过期资产清理 Job；
- 公共 Bucket 已完成真实直传集成测试；私有 Bucket 可通过同一手动测试设置 `MEDIA_TEST_USAGE=REFUND_EVIDENCE` 验证。