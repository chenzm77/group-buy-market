# Media 上下文开发笔记

Media 是电商的资源支撑上下文。它把阿里云 OSS 的凭据、桶、对象键和签名规则收在一个服务里，对业务提供上传、验收和访问能力。拿商品图来说，Media 知道这份文件存在哪里、是否验收通过，Goods 决定它是不是某个 SPU 的主图。User 对头像也只管理自己的业务引用。

## 资源记录和文件

上传从一条 `media_asset` 记录开始。`assetId` 是 Media 给资源分配的 UUID。OSS 则用桶名和 `objectKey` 定位文件。表里还记着上传者、用途、声明的大小、实际大小、`Content-Type`、ETag 和状态。浏览器拿到的上传链接和下载链接是访问凭证，`assetId` 在对应资源的生命周期内保持稳定。[资源表](docs/sql/v1.0/V100__media_asset.sql) · [MediaAsset 聚合](group-buy-market-media-domain/src/main/java/com/github/chenzm77/media/domain/asset/model/aggregate/MediaAsset.java)

`MediaUsage` 决定一类资源的存储范围、对象键前缀和上传约束。对象键按 `media/<用途前缀>/<UTC 年>/<月>/<assetId>.<扩展名>` 生成，权限由桶和签名控制。新增一种资源时，先看它是否需要不同的格式、大小或访问策略。例如商品封面可以复用 `PRODUCT_IMAGE`，售后视频则需要自己的上传规则。[MediaUsage](group-buy-market-media-domain/src/main/java/com/github/chenzm77/media/domain/asset/model/vo/MediaUsage.java)

| 用途 | 对象键前缀 | 桶 | 大小上限 |
| --- | --- | --- | --- |
| `AVATAR` 头像 | `media/avatar/` | 公共读、私有写 | 5 MiB |
| `PRODUCT_IMAGE` 商品图 | `media/product/` | 公共读、私有写 | 10 MiB |
| `REFUND_EVIDENCE` 退款凭证 | `media/refund/` | 私有读写 | 10 MiB |

这三类用途都接受 JPEG、PNG 和 WebP。Media 已支持退款凭证这种资源类型，按退款单关联 `assetId` 和判断查看权限属于 Refund 后续的业务接入。

## 浏览器直传与资源验收

文件由浏览器直接传给 OSS，Media 负责决定允许写入哪个对象。用户在页面上选图并确认上传后，前端依次执行三步。

1. 调用 `POST /api/media/uploads/create`，提交文件名、大小、`Content-Type` 和用途。Media 校验申请，分配 `assetId` 和对象键，保存 `PENDING` 记录，再返回 `uploadUrl`、`expiresAt` 和 `requiredHeaders`。
2. 用 `uploadUrl` 向 OSS 发 `PUT`。请求体是文件本身，请求头原样使用 `requiredHeaders`。等 OSS 返回成功，前端继续确认。
3. 调用 `POST /api/media/uploads/confirm`，提交 `assetId`。Media 校验当前用户是不是上传者，再读取 OSS 元数据，核对大小和 `Content-Type`。通过后保存 ETag、实际大小及激活时间，把资源改为 `ACTIVE`，同时为公开资源返回 `publicUrl`。[上传契约](group-buy-market-media-api/src/main/java/com/github/chenzm77/media/api/IMediaService.java) · [上传凭证](group-buy-market-media-api/src/main/java/com/github/chenzm77/media/api/dto/UploadTicketDTO.java) · [应用编排](group-buy-market-media-app/src/main/java/com/github/chenzm77/media/app/asset/MediaApplicationService.java)

**保留 `confirm` 是因为 OSS 写入成功和 Media 验收成功发生在不同的时刻。** `PENDING` 表示已分配上传位置，文件可能还没写入，也可能已经写入但前端尚未通知 Media。`ACTIVE` 表示 Media 已查到符合申请的文件，可以交给业务使用。`publicUrl` 是公开图片验收后顺手返回的访问地址。用户拿到这个地址后，可以在保存资料或创建商品时把它绑定到业务对象上。

类似的直传分步在生产平台也存在。Slack 在文件传完后要求调用 `completeUploadExternal`。Shopify 支持先直传、再登记素材，等尺寸处理或转码结束后进入 `READY`。我们用 `confirm` 同步核对元数据，验收通过即可使用。文件内容审核、压缩和多尺寸生成可以各自在有需求时定义就绪条件。[Slack 上传流程](https://docs.slack.dev/messaging/working-with-files/) · [Shopify 素材流程](https://shopify.dev/docs/apps/build/product-merchandising/products-and-collections/manage-media)

### 预签名 URL 和禁止覆盖

Media 的 OSS Client 用配置的 AccessKey 在本地生成签名。上传使用 `PUT`，默认有效 10 分钟。私有下载使用 `GET`，默认有效 5 分钟。实际的文件传输请求到达 OSS 时，OSS 校验签名和权限。到 `confirm` 时，Media 才会向 OSS 发请求读取对象元数据。[OSS Client 装配](group-buy-market-media-app/src/main/java/com/github/chenzm77/media/app/config/OssClientConfig.java) · [OSS 适配器](group-buy-market-media-infrastructure/src/main/java/com/github/chenzm77/media/infrastructure/adapter/oss/AliyunOssObjectStorageProvider.java) · [部署配置](../deploy/nacos/configs/extensions/group-buy-market-media-oss.yaml)

上传链接在有效期内可以重复使用，`confirm` 只改变业务状态。为保证已验收的对象内容稳定，Media 将 `x-oss-forbid-overwrite: true` 和 `Content-Type` 一起签入上传 URL，并通过 `requiredHeaders` 返回给前端。OSS 会拒绝对已有对象的同名写入，返回 `409 FileAlreadyExists`。浏览器跨域直传要求桶的 CORS 允许这些请求头。禁止覆盖适用于从未启用版本控制的桶，启用过再暂停也会使这个请求头失效。[OSS 的 PutObject 规则](https://help.aliyun.com/en/oss/developer-reference/putobject) · [V4 URL 签名](https://help.aliyun.com/zh/oss/developer-reference/add-signatures-to-urls) · [CORS 配置](https://help.aliyun.com/zh/oss/user-guide/configure-cross-origin-resource-sharing)

### 三步失败各自重试

| 遇到的情况 | 如何继续 |
| --- | --- |
| 申请上传的响应丢失 | 重新申请。每次成功申请会分配新的 ID 和对象键，第一次的记录可能留在 `PENDING` |
| `PUT` 卡住或网络超时 | 链接仍有效时，用同一凭证重传同一个文件。若收到 `FileAlreadyExists`，用原 `assetId` 继续确认，由 Media 核对已有文件 |
| `confirm` 超时或临时失败 | 重试同一个 `assetId`。已经 `ACTIVE` 的资源直接返回已保存的结果 |
| `confirm` 确认元数据不符 | 按正确的文件重新申请上传 |

并发确认时，可能有两个请求都读取到 `PENDING`。MySQL 更新按旧 `version` 匹配，只有一个请求能提交状态变化。另一个请求会收到并发冲突，等成功的一方提交后，再用同一个 `assetId` 确认就能读到已保存的结果。[乐观锁 SQL](group-buy-market-media-infrastructure/src/main/resources/mybatis/mapper/MediaAssetMapper.xml) · [并发冲突处理](group-buy-market-media-infrastructure/src/main/java/com/github/chenzm77/media/infrastructure/adapter/repository/MediaAssetRepositoryImpl.java)

## 公开图片、受限附件和 CDN

当前采用两个桶。商品图和公开头像直接返回公共读桶的长期 URL。User 和 Goods 保存这个 URL，Search 也可以在索引里保存并直接输出主图 URL。曾考虑把这些字段统一改成 `assetId`，在每次展示时找 Media 签发短期链接。在当前规模下，保留 URL 能让展示链路直接从各自的数据源返回。公共读桶的地址可匿名访问，外网读取按 OSS 规则计费。[User 表](../group-buy-market-user/docs/sql/v1.0/V100__user_schema.sql) · [Goods 表](../group-buy-market-goods/docs/sql/v1.0/V100__goods_schema.sql) · [Search 结果映射](../group-buy-market-search/group-buy-market-search-app/src/main/java/com/github/chenzm77/search/app/service/SearchApplicationService.java)

将来接 CDN 时，Media 的 `public-base-url` 可以指向图片分发域名，展示桶可以改成私有，由 CDN 授权回源。CDN 缓存命中时直接返回图片，缓存未命中才回源取图。私有回源限制了匿名用户直读 OSS，公开图片域名仍要按自己的用量计费。业务字段继续承载 URL，已有 OSS 直链需要在切私有前迁移到新域名。受限附件继续使用独立的私有桶。[Media 配置](../deploy/nacos/configs/extensions/group-buy-market-media-oss.yaml) · [阿里云私有回源](https://help.aliyun.com/zh/cdn/user-guide/grant-alibaba-cloud-cdn-access-permissions-on-private-oss-buckets)

当前 `POST /api/media/download-url` 只给当前用户拥有的 `ACTIVE` 私有资源签发临时链接。通用的业务接法是由 Refund 等业务上下文按退款单判断谁能看，再找 Media 为该单关联的 `assetId` 签发。那个接法需要单独定义内部签发入口和调用权限。浏览器拿到短期 `GET` URL 后直接向 OSS 读取文件。[现有下载用例](group-buy-market-media-app/src/main/java/com/github/chenzm77/media/app/asset/MediaApplicationService.java)

## 删除语义与事务边界

换头像和换商品图是对业务引用的修改。`ACTIVE` 只记录 Media 验收结果，连已下架、可恢复的商品草稿或历史记录都可能继续引用一张旧图。已确认素材以保留为默认策略。长期 `PENDING` 的记录和对象属于待验收上传的清理范围，当前服务尚无自动回收任务。规模化清理正式素材要先定义哪些引用需要保留，例如 Shopify 用 `Used in` 筛选素材，阿里巴巴国际站还把回收站里的商品计作引用。[Shopify 素材查询](https://shopify.dev/docs/api/admin-graphql/latest/queries/files) · [国际站图片银行](https://so.alibaba.com/s/CGS/category?category=1000059839&categoryId=1000059839&knowledge=20143843&language=zh&pageId=127&questionId=20143843)

`confirm` 读 OSS，写 MySQL。仓库仍暴露的 `DELETE /api/media/assets/delete` 则会改动两边。它校验上传者，先删 OSS 对象，再在 MySQL 标记 `DELETED`。Spring 事务只覆盖 MySQL。OSS 删除成功后，数据库若更新冲突或提交失败，可能留下仍为 `ACTIVE` 的记录。`confirm` 也可能刚读完 OSS 元数据，就遇到这类删除。[现有删除实现](group-buy-market-media-app/src/main/java/com/github/chenzm77/media/app/asset/MediaApplicationService.java) · [删除契约](group-buy-market-media-api/src/main/java/com/github/chenzm77/media/api/IMediaService.java)

若以后落地正式的删除用例，可以先用乐观锁提交 `DELETING`，再调用 OSS 删除，最后标记 `DELETED`。删除和确认先在数据库竞争状态，OSS 失败时保留可重试记录。`DELETING` 属于讨论过的方案，当前状态只有 `PENDING`、`ACTIVE` 和 `DELETED`。[资源状态](group-buy-market-media-domain/src/main/java/com/github/chenzm77/media/domain/asset/model/vo/MediaAssetStatus.java)

## 分层和代码阅读顺序

| 模块 | 职责 |
| --- | --- |
| `api` | `IMediaService`、上传下载 DTO 及网关路由声明 |
| `trigger` | Dubbo 接入，从网关传来的 `x-gbm-user-id` 取用户 ID，委托应用服务 |
| `app` | 编排申请、验收、签发和删除，定义 `ObjectStorageProvider` 防腐接口 |
| `domain` | `MediaAsset` 表达归属、状态和上传约束。领域服务通过仓储落库 |
| `infrastructure` | 调用阿里云 OSS SDK，使用 MyBatis 保存和恢复资源记录 |
| `types` | 媒体服务响应码 |

顺着 `IMediaService`、`MediaServiceRpc`、`MediaApplicationService` 读，可以看到同一个用例是怎么由网关进入、怎样通过防腐层访问 OSS，以及哪些规则由 `MediaAsset` 和领域服务处理。换一种对象存储时，签名、访问策略和元数据读取的差异主要落在 `ObjectStorageProvider` 的实现中。[RPC 入口](group-buy-market-media-trigger/src/main/java/com/github/chenzm77/media/trigger/rpc/MediaServiceRpc.java) · [应用服务](group-buy-market-media-app/src/main/java/com/github/chenzm77/media/app/asset/MediaApplicationService.java) · [存储接口](group-buy-market-media-app/src/main/java/com/github/chenzm77/media/app/acl/ObjectStorageProvider.java) · [领域服务](group-buy-market-media-domain/src/main/java/com/github/chenzm77/media/domain/service/impl/MediaDomainServiceImpl.java)

应用服务测试覆盖上传凭证请求头、资源验收和下载归属校验。仓库另外提供需要真实桶的手工联调，包含用同一票据重复上传时 OSS 应返回 `409` 的检查。[应用服务测试](group-buy-market-media-app/src/test/java/com/github/chenzm77/media/app/asset/MediaApplicationServiceTest.java) · [OSS 手工联调](group-buy-market-media-trigger/src/test/java/com/github/chenzm77/media/integration/MediaOssManualIntegrationTest.java)
