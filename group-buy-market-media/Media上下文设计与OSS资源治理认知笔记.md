# Media 上下文设计与 OSS 资源治理认知笔记

## 1. 我为什么会意识到项目需要一个 Media 上下文

一开始看用户头像上传时，很容易把它理解成 User 服务里的一个普通功能：

```text
前端选择头像
→ 把图片交给 User
→ User 上传 OSS
→ User 保存 URL
```

但继续看 Goods、Refund 等服务以后，会发现文件上传并不是 User 自己的业务。

项目里至少会出现：

```text
用户头像
商品主图
商品轮播图
SKU 图片
退款凭证
未来可能出现的签收证明、发票、客服附件
```

如果每个业务服务都各自接入 OSS，就会逐渐出现这些问题：

```text
User 自己维护一套 OSS SDK 和密钥
Goods 再维护一套
Refund 再维护一套

每个服务分别决定：
文件能多大
允许哪些格式
objectKey 怎么生成
资源放哪个 Bucket
资源是公开还是私有
怎么删除
怎么换域名
```

这显然不是合理的职责划分。

所以我最后意识到：

```text
头像属于 User 的业务资料，
但头像文件本身属于 Media 的资产。

商品图片属于 Goods 的业务资料，
但商品图片文件本身仍然属于 Media 的资产。
```

业务服务关心的是：

```text
这个用户的头像是哪一个资源
这个 SPU 使用哪些商品图片
这笔退款关联哪些凭证
```

Media 关心的是：

```text
文件是否合法
文件放在哪里
是否真的上传成功
资源是公开还是私有
谁能删除
如何生成访问地址
```

这就是 Media 限界上下文成立的原因。

---

## 2. Media 和其他业务上下文是什么关系

Media 不应该反过来理解 User、Goods、Refund 的业务流程。

它不应该调用：

```text
User
Goods
Order
Refund
```

它只通过 `usage` 理解资源规则，例如：

```text
AVATAR
PRODUCT_IMAGE
REFUND_EVIDENCE
```

这些不是服务名称，而是资源用途。

Media 根据用途决定：

```text
允许的 MIME 类型
最大文件大小
objectKey 目录
PUBLIC / PRIVATE 安全域
最终进入哪个 Bucket
```

至于这个 `assetId` 最后绑定到了哪个用户、哪个 SPU、哪笔退款，是对应业务上下文自己的事情。

因此它们之间更合理的关系是：

```text
业务服务持有资源引用
Media 持有资源本身的主权
```

---

## 3. 前端、Media 和 OSS 的配合流程是怎么一步步推导出来的

这套流程不是为了显得架构复杂而人为设计出来的。

它其实是沿着几个非常实际的约束，一步一步被推导出来的。

### 3.1 第一反应：让前端把文件交给 Media，再由 Media 上传 OSS

最直观的流程是：

```text
前端把文件上传给 Media
→ Media 接收完整文件字节
→ Media 再把文件上传到 OSS
```

但这会让 Media 成为文件流量中转站。

同一份文件要经过两段传输：

```text
前端 → Media
Media → OSS
```

这样会造成：

```text
占用 Media 的带宽
占用应用服务器连接和线程
增加一次完整网络传输
大文件容易拖慢或压垮业务服务
应用服务器扩容成本被文件流量放大
```

Media 真正需要做的是校验规则、管理资产和控制权限，并不需要读取和搬运每一个文件字节。

所以第一个结论是：

```text
不要让后端做文件中转站，文件字节应该由前端直接传给 OSS。
```

---

### 3.2 前端直传带来的新问题：Bucket 不可能允许任何人随便写

流程变成前端直传以后：

```text
前端 → OSS
```

但 OSS Bucket 不可能配置成 `public-read-write`，否则互联网中的任何人都可以：

```text
往 Bucket 上传垃圾文件
覆盖或污染对象
持续消耗存储和流量费用
利用我们的 Bucket 托管非法内容
```

所以写入 Bucket 必须是经过认证和授权的操作。

对阿里云 OSS 来说，这个受信任身份通常是获得 RAM Policy 授权的 RAM 用户，例如拥有：

```text
oss:PutObject
```

于是第二个结论是：

```text
前端想直传 OSS，这次 PUT 就必须能够证明自己代表一个有写权限的 RAM 身份。
```

---

### 3.3 RAM 密钥又绝对不能放在前端

最简单的认证方式似乎是把 RAM 用户的 AccessKeyId 和 AccessKeySecret 交给前端，让前端直接调用 OSS。

但前端代码和网络请求对用户都是可见的。只要长期密钥进入浏览器，就可以被开发者工具、抓包或反编译直接拿走。

拿到密钥的人获得的不是“一次上传权限”，而是该 RAM 用户拥有的全部长期权限，可以脱离我们的前端持续调用 OSS。

因此：

```text
RAM 长期密钥只能留在可信任的后端环境中，绝不能进入前端。
```

这就出现了一个看起来矛盾的局面：

```text
文件字节应该由前端直传 OSS
但写权限凭证只能放在后端 Media
```

预签名 URL 正是用来解决这个矛盾的。

---

### 3.4 最终推导出的方案：Media 签票，前端直传，OSS 验票

Media 不把长期密钥交给前端，而是使用 RAM 凭证在本地生成一张权限被严格缩小的短期上传票据：

```text
只允许 PUT
只允许写入指定 Bucket
只允许写入指定 objectKey
请求头必须匹配
只在很短的时间内有效
```

这个票据就是 `uploadUrl`。

于是最终三方分工变成：

```text
前端：选择文件，向 Media 申请上传资格，拿 uploadUrl 直传 OSS
Media：校验业务规则，确定 Bucket 和 objectKey，使用 RAM 密钥签发 uploadUrl
OSS：接收文件字节，校验 URL 签名和 RAM 权限，通过后才真正写入
```

流程可以概括成：

```text
前端 → Media：我想上传这个文件
Media → 前端：这是针对指定对象、短期有效的上传票据
前端 → OSS：携带票据直接上传文件
OSS：验证票据代表的 RAM 身份是否有权执行 PutObject
```

所以这套最佳实践的核心是：

```text
控制流经过 Media
数据流不经过 Media
```

Media 掌握规则与长期凭证，前端承担文件传输，OSS 负责最终权限校验和对象存储。

这不是单纯“用了一个预签名 URL”，而是性能约束和安全约束共同推导出的结果。

完整流程是：

```text
1. 前端 → Media.createUpload
2. Media 保存 PENDING 资产并返回 assetId + uploadUrl + expiresAt
3. 前端 → OSS，使用 uploadUrl 执行 PUT
4. OSS 返回 200
5. 前端 → Media.confirmUpload(assetId)
6. Media → OSS，执行 HEAD 获取真实元数据
7. Media 核对大小和 Content-Type
8. Media 将资产从 PENDING 改为 ACTIVE
```

Media 不转发图片字节，所以不会成为大文件流量中转站。

实际的数据流是：

```text
前端 → OSS
```

Media 只负责规则、签名和确认。

---

## 4. 我对 OSS 几个概念的理解

### 4.1 Bucket

Bucket 是 OSS 中较粗粒度的存储和权限边界。

它不是业务表，也不是一张图片对应一个 Bucket。

可以把它理解成一块具**有统一访问策略的存储空间。**

---

### 4.2 objectKey

`objectKey` 是文件在 Bucket 内部的唯一位置。

当前 Media 生成 objectKey 的固定结构是：

```text
media/{usage对应目录}/{yyyy}/{MM}/{assetId}.{根据Content-Type生成的扩展名}
```

每一段的含义是：

```text
media                  → Media 上下文统一前缀
usage对应目录           → avatar / product / refund
yyyy/MM                → 资源创建时的 UTC 年月
assetId                → Media 生成的 UUID，保证对象名称唯一
扩展名                  → 根据 image/jpeg、image/png、image/webp 生成
```

不同 usage 对应：

```text
AVATAR          → media/avatar/{yyyy}/{MM}/{assetId}.{ext}
PRODUCT_IMAGE   → media/product/{yyyy}/{MM}/{assetId}.{ext}
REFUND_EVIDENCE → media/refund/{yyyy}/{MM}/{assetId}.{ext}
```

例如：

```text
media/avatar/2026/08/550e8400-e29b-41d4-a716-446655440000.jpg
```

它不包含域名，也不是 URL。

完整定位一个 OSS 对象需要：

```text
Bucket + objectKey
```

我们不使用用户原始文件名作为最终 objectKey，而是使用 `assetId`，因为这样可以：

```text
避免重名覆盖
避免暴露原文件名
由 Media 完全控制目录结构
```

文件扩展名也根据 `Content-Type` 生成，不信任前端传来的后缀。

---

### 4.3 uploadUrl

`uploadUrl` 是短期 PUT 预签名 URL。

它只用于上传，默认有效 10 分钟。

它不是 OSS 对象长期保存的属性，所以在 OSS 控制台里看不到一个叫 uploadUrl 的字段。

这里有一个很大的认知误区：我一开始一直以为 uploadUrl 是 Media 请求 OSS 拿回来的。

我原本理解的过程是：

```text
Media 携带 RAM 身份请求 OSS
→ OSS 判断它有写权限
→ OSS 返回一个 uploadUrl
→ Media 再把 uploadUrl 交给前端
```

但真实过程不是这样。

`generatePresignedUrl` 通常不会向 OSS 发起网络请求。Media 在本地使用：

```text
OSS SDK
AccessKeyId
AccessKeySecret
Region
Bucket
objectKey
HTTP Method（PUT）
Content-Type
过期时间
```

计算出签名，然后把签名参数拼进 URL：

```text
Media 本地捏合出 uploadUrl
```

这一点其实非常精妙。

按照最符合直觉的设计，签发上传地址应该需要一次远程通信：

```text
前端 → Media：申请上传
Media → OSS：请给这个对象生成一个可上传 URL
OSS → Media：返回 uploadUrl
Media → 前端：返回 uploadUrl
前端 → OSS：上传文件
```

但预签名机制把签发阶段的 `Media → OSS → Media` 整段往返省掉了：

```text
前端 → Media：申请上传
Media：在本地计算签名并生成 uploadUrl
Media → 前端：返回 uploadUrl
前端 → OSS：上传文件，OSS 此时才验签和鉴权
```

也就是说，阿里云把一套双方都知道的签名算法定义好了：

```text
Media 持有秘密，可以计算签名
OSS 持有验证能力，可以在收到真实请求时验证签名
```

Media 不需要先问 OSS“这张票能不能发”，而是按照协议直接签票；OSS 也不需要提前保存这张票，只在真正收到 PUT 时根据 URL 中的信息重新计算和验证。

因此它同时实现了：

```text
省掉签发阶段的一次网络往返
OSS 不需要保存每一张临时票据
长期密钥不离开 Media
文件字节不经过 Media
最终权限仍然由 OSS 掌握
```

它不是绕过 OSS 鉴权，而是把鉴权从“生成 URL 时”延迟到了“真正使用 URL 时”。

所以更准确的说法不是：

```text
Media 向 OSS 申请 uploadUrl
```

而是：

```text
Media 使用 RAM 凭证，代表该 RAM 身份签发一张短期 PUT 授权票据。
```

真正的权限校验发生在前端使用这个 URL 执行 PUT 时：

```text
前端携带预签名 URL 请求 OSS
→ OSS 重新计算并校验签名
→ 检查 URL 是否过期
→ 检查 Method、Bucket、objectKey、请求头是否匹配
→ 检查对应 RAM 身份是否真的拥有 oss:PutObject
→ 全部通过后才允许写入
```

这里还有一个很容易继续误解的点：

```text
能够生成 uploadUrl，不代表这个 URL 一定有权上传。
```

SDK 只负责根据输入的密钥计算签名，它在本地生成 URL 时不会替我们向 OSS 验证 RAM Policy。

我们真实联调时就遇到了这个过程：

```text
1. Media 成功生成 uploadUrl。
2. curl 使用 uploadUrl 执行 PUT。
3. OSS 返回 403 AccessDenied。
4. 错误明确指出缺少 oss:PutObject。
5. 给 RAM 用户增加 Bucket 读写权限后，同一个流程上传成功。
```

这说明安全边界始终在 OSS：

```text
Media 可以签票，
但 OSS 才是最终验票并决定是否放行的一方。
```

Bucket 即使是 `public-read`，也只是允许匿名读取，绝不等于允许匿名写入。

前端能写入的原因不是 Bucket 公共写，而是这次 PUT 请求携带了一个由具备写权限的 RAM 身份签出的有效凭证。

---

### 4.4 downloadUrl

当 Bucket ACL 为私有时，对象仍然有固定地址：

```text
https://gbm-media-private.oss-cn-beijing.aliyuncs.com/{objectKey}
```

但这个地址不能匿名访问。直接使用“Bucket 域名 + objectKey”请求资源时，OSS 会返回 403。

因此私有资源不能像头像和商品图一样保存一个长期可用的 publicUrl。每次访问都需要由 Media 先完成资产权限校验，再生成一个短期 `downloadUrl`。

它和 uploadUrl 的原理相同：

```text
Media 使用拥有该 private Bucket 读取权限的 RAM 用户
→ 在本地使用 OSS SDK、AccessKeyId 和 AccessKeySecret
→ 对 GET + Bucket + objectKey + 过期时间计算签名
→ 生成短期 downloadUrl
→ 前端拿 downloadUrl 直接访问 OSS
```

Media 不是向 OSS 请求并领取 downloadUrl，而是在本地代表有 `oss:GetObject` 权限的 RAM 身份签发短期 GET 授权票据。

这里同样省掉了一次直觉上似乎必需的通信：

```text
不存在 Media → OSS 申请 downloadUrl → OSS 返回 downloadUrl 这一步。
```

Media 本地签出 GET 票据后立即返回，只有前端真正使用 downloadUrl 时才访问 OSS。OSS 也只在这次真实 GET 请求到来时验签、检查过期时间和 RAM 的 `GetObject` 权限。

真正下载时，OSS 才会验证：

```text
签名是否正确
URL 是否过期
请求是否为 GET
Bucket 和 objectKey 是否匹配
签名所代表的 RAM 身份是否拥有 oss:GetObject
```

当前私有 downloadUrl 默认有效 5 分钟，不写入数据库。过期后必须重新经过业务鉴权，再由 Media 生成新的 URL。

---

### 4.5 publicUrl

公共资源确认成功后，可以通过下面的形式稳定访问：

```text
https://gbm-media-public.oss-cn-beijing.aliyuncs.com/{objectKey}
```

这才是业务服务和前端日常展示图片时使用的 URL。

---

### 4.6 ETag

ETag 是 OSS 返回的对象标识，可以辅助判断对象是否变化和确认上传结果。

但不能简单认为：

```text
ETag 永远等于文件 MD5
```

分片上传、加密等场景下并不成立，所以它只是对象元数据，不应该被建模成通用文件哈希。

---

### 4.7 Content-Type 和 size

前端可以直接从浏览器 `File` 对象获取：

```text
file.name
file.type
file.size
```

`file.size` 是字节数，不是前端估算出来的值。

Media 在申请阶段保存声明值，上传完成后再从 OSS 读取真实值：

```text
declaredSize  ← 前端申请时声明
actualSize    ← OSS HEAD 返回
```

两者不一致时拒绝激活资源。

---

## 5. 为什么最终只安排 public 和 private 两个 Bucket

我一开始会自然地产生一个疑问：

```text
头像是不是一个 Bucket
商品主图是不是一个 Bucket
退款凭证是不是又一个 Bucket
```

后来发现，Bucket 不应该简单按照每个业务类型拆分。

对当前项目来说，真正有意义的第一层划分是访问安全域：

```text
gbm-media-public
gbm-media-private
```

### 5.1 public Bucket

用于天然可以公开的资源：

```text
用户头像
商品主图
商品轮播图
SKU 图片
未来的活动 Banner
```

配置：

```text
Bucket ACL：公共读
阻止公共访问：关闭
Media RAM：读写
```

匿名用户可以读取对象，但不能上传、删除或修改 Bucket 配置。

---

### 5.2 private Bucket

用于不应该被互联网长期匿名访问的资源：

```text
退款凭证
身份证明
物流签收证明
发票或订单附件
客服敏感附件
```

配置：

```text
Bucket ACL：私有
阻止公共访问：开启
Media RAM：读写
```

即使别人知道固定对象地址，直接打开也会得到 403。

---

### 5.3 为什么不是所有资源都放 private

理论上所有资源都放私有 Bucket，再为每张头像和商品图不断签发临时 URL，也能工作。

但头像和商品图是高频公开资源：

```text
商品列表一次展示很多图片
搜索结果一次展示很多图片
用户信息到处展示头像
```

如果每次查询都先调用 Media 批量换 URL，会引入：

```text
额外 RPC
额外延迟
Media 读链路压力
URL 频繁过期
缓存复杂度
```

这些资源本身又没有保密价值，所以公开读更符合实际需求。

---

### 5.4 为什么不是所有资源都放 public

只要前端展示公共资源，用户就能在开发者工具里看到 public URL。

而且这个 URL 可以：

```text
长期访问
复制
转发
写入日志
被搜索引擎或第三方收集
```

这对头像和商品图没有问题，但对退款凭证明显不合理。

随机 objectKey 只能降低被猜中的概率，不能代替权限控制。

---

## 6. Bucket ACL、阻止公共访问和 RAM 到底是什么关系

这三个概念很容易听起来像一回事，但实际上分别解决不同问题。

### 6.1 Bucket ACL

ACL 描述 Bucket 当前基础访问级别：

```text
公共读写：匿名用户可以读写，不应该使用
公共读：匿名用户可以读，写操作仍需授权
私有：匿名用户不能读写
```

---

### 6.2 阻止公共访问

它不是第四种 ACL，而是一个更高优先级的公共权限总保险。

开启后：

```text
公共读 ACL 会被忽略
公共读写 ACL 会被忽略
含有公共访问语义的 Policy 会被拦截
以后也不能继续创建公共授权
```

所以它的作用不是决定谁能进控制台改配置。

它只是在企业层面保证：

```text
这个 Bucket 无论如何都不能被误配置成允许匿名访问。
```

---

### 6.3 RAM 权限

RAM 决定一个明确的受信任身份能够做什么。

Media 使用的 RAM 用户至少需要：

```text
oss:PutObject
oss:GetObject
oss:DeleteObject
```

所以：

```text
ACL / 阻止公共访问
→ 主要讨论匿名用户

RAM Policy
→ 讨论 Media 这个已认证身份
```

私有 Bucket 开启阻止公共访问后，Media 仍然可以使用 RAM 凭证操作资源，签名 URL 也仍然可以访问，因为这不是匿名请求。

---

## 7. 私有资源为什么要使用临时 URL

私有对象其实也有固定地址：

```text
https://gbm-media-private.oss-cn-beijing.aliyuncs.com/{objectKey}
```

但这个地址本身不能匿名访问。

当用户需要查看退款凭证时，流程应该是：

```text
前端请求 Refund 查看某笔退款凭证
→ Refund 判断当前用户能不能查看这笔退款
→ Refund 持有 assetId，请求 Media 生成临时下载地址
→ Media 校验资产为 ACTIVE、PRIVATE
→ Media 使用 RAM 凭证在本地生成短期 GET 预签名 URL
→ 前端使用临时 URL 直接访问 OSS
```

这里要注意：

```text
Media 不是联网找 OSS “申请”一个 URL。
```

Media 是使用凭证在本地生成一段 OSS 可以验证的签名。

临时 URL 在开发者工具里仍然看得见，这是无法避免的。

区别不在于“用户看不见”，而在于：

```text
URL 很快过期
用户无法自行续期
过期后必须重新经过业务鉴权
没有签名时固定地址无法访问
```

当前默认私有下载 URL 有效 5 分钟。

---

## 8. 公共资源和私有资源在业务表中保存什么

这是设计过程中比较纠结的一点。

### 8.1 如果业务表只保存 publicUrl

优点是简单，查询时可以直接返回。

缺点是业务表只认识一个存储地址，不认识资产身份：

```text
资源删除和替换不好追踪
无法确认 URL 是否来自 Media
OSS / Bucket / 域名迁移可能牵连业务表
```

---

### 8.2 如果业务表只保存 assetId

资产身份很稳定，但如果 User、Goods、Search 每次读取都去 Media 换 URL，会让 Media 进入高频核心读链路。

尤其商品列表和搜索结果一次会返回很多图片，很容易形成额外 RPC 和批量解析压力。

---

### 8.3 当前最终决策

公共资源：

```text
业务表保存 assetId + publicUrl
```

其中：

```text
assetId 是资产身份
publicUrl 是读取快照
```

User、Goods、Search 查询时直接返回 URL，不实时调用 Media。

私有资源：

```text
业务表只保存 assetId
临时 URL 永不入库
```

每次访问私有资源重新鉴权和签名。

以后如果使用自定义 CDN / CNAME 域名，业务表中的 publicUrl 可以保持更稳定，底层从 OSS 迁移到其他存储时也不必改变业务域名。

---

## 9. OSS 和 CDN 的关系

当前项目直接使用 OSS 域名：

```text
https://gbm-media-public.oss-cn-beijing.aliyuncs.com
```

这对当前阶段足够。

但 OSS 解决的是对象存储问题，CDN 更偏向：

```text
就近分发
缓存加速
降低 OSS 回源压力
使用自定义资源域名
统一缓存和防盗链策略
```

以后可以绑定类似：

```text
https://media.example.com
```

此时业务服务依然保存 publicUrl，但这个 URL 不再暴露具体 Bucket 和 Region。

因此 publicUrl 是公开资源的读取地址，而真正稳定的资产身份仍然是 assetId。

当前没有必要为了未来 CDN 提前制造复杂度，但 Media 必须保留切换公共基础域名的能力。

---

## 10. MediaUsage 是整个资源规则的入口

我们最终没有让调用方直接传：

```text
bucketName
storageScope
objectPath
maxSize
```

调用方只传业务用途：

```text
AVATAR
PRODUCT_IMAGE
REFUND_EVIDENCE
```

MediaUsage 决定：

| usage | 安全域 | 最大大小 | 类型 |
|---|---|---:|---|
| AVATAR | PUBLIC | 5 MB | JPEG / PNG / WebP |
| PRODUCT_IMAGE | PUBLIC | 10 MB | JPEG / PNG / WebP |
| REFUND_EVIDENCE | PRIVATE | 10 MB | JPEG / PNG / WebP |

这样可以保证：

```text
前端不能把退款凭证伪装成 private/public 参数
前端不能自己选择 Bucket
前端不能自己指定 objectKey
```

资源用途是领域语义，Bucket 只是基础设施实现。

---

## 11. Media 的领域模型应该怎么理解

### 11.1 MediaAsset

MediaAsset 有稳定的 `assetId`，有生命周期：

```text
PENDING → ACTIVE → DELETED
    └────────────→ DELETED
```

它既是实体，也是聚合根。

聚合根并不要求内部必须包含多个实体。

当前 Media 没有跨多个实体的不变量，所以它是一个单实体聚合：

```text
实体本身就是一致性边界
```

它负责维护：

```text
创建时由 usage 确定安全域
上传元数据必须和申请一致
只有 PENDING 可以激活
只有 ACTIVE + PRIVATE 可以生成私有下载地址
删除状态必须收敛
```

这些行为放在实体中是有意义的，不是为了 DDD 而强行充血。

但聚合不应该通过全量 setter 绕过行为方法随意改状态，所以后续可以继续收紧 `@Data` 带来的 setter 暴露。

---

### 11.2 几个枚举是不是值对象

严格来说：

```text
MediaAssetStatus 是领域状态枚举
StorageScope 是领域类型枚举
MediaUsage 是携带规则的领域策略枚举
```

它们具有值语义，放在 `model.vo` 目录不算错误，但它们不是经典意义上由多个字段组成、带相等性规则的值对象。

更准确的称呼是“领域枚举”。

真正典型的值对象包括：

```text
UploadRequest
StorageObjectMetadata
UploadAuthorization
DownloadAuthorization
```

`UploadTicket` 则更像领域操作结果，因为它同时包含 MediaAsset 实体和 UploadAuthorization。

---

## 12. RPC 契约为什么最后必须收敛

一开始很容易把 MediaAsset 的完整字段映射成一个 MediaAssetDTO 返回出去：

```text
ownerId
usage
storageScope
objectKey
contentType
size
status
createdAt
activatedAt
publicUrl
```

但前端调用 `confirmUpload` 的目的只是：

```text
确认上传是否成功
拿到公共资源 URL
```

把整条资产记录返回出去，会造成：

```text
内部存储模型泄漏
无关字段扰乱接口语义
调用方误以为这些字段都应该依赖
以后内部模型调整时 RPC 契约跟着变化
```

所以最终契约收敛为：

### createUpload

请求：

```text
fileName
contentType
size
usage
```

响应：

```text
assetId
uploadUrl
expiresAt
```

`objectKey`、`storageScope`、`contentType` 都是 Media 内部已经知道的信息，没有必要再返回。

### confirmUpload

请求：

```text
assetId
```

响应：

```text
assetId
publicUrl
```

RPC 成功本身就代表确认成功，不需要再返回 `status=ACTIVE`。

私有资源的 `publicUrl` 为 null。

### createDownloadUrl

请求：

```text
assetId
```

响应：

```text
assetId
downloadUrl
expiresAt
```

### deleteAsset

请求：

```text
assetId
```

无返回体。

原先的 `queryAsset` 没有明确调用方，只是在暴露完整资产记录，所以最终删除。

Java 真正让人觉得冗余的原因，往往不是“类多”，而是：

```text
每一层都创建一个大而全的模型
然后机械复制全部字段
```

按用例建立最小契约以后，类依然存在，但语义会清楚很多。

---

## 13. 为什么 Media 的 RPC 写接口不需要 TCC

`createUpload` 确实是一个 RPC 写指令，因为它会创建一条 PENDING 资产记录。

但“写接口”并不天然等于“必须 TCC”。

真正需要判断的是：

```text
失败以后会造成什么业务代价
中间状态会不会占用稀缺资源
重复执行会不会伤害其他业务主体
是否必须保证多个上下文同时成功或同时失败
```

Media 的特点是：

```text
不扣钱
不锁库存
不占优惠券
不占拼团名额
不改变订单状态
不影响其他用户获得稀缺资源
```

重试 `createUpload` 只会产生：

```text
一个新的 assetId
一条新的 PENDING 记录
一个新的 objectKey
```

前一条未使用记录可以后续清理。

---

## 14. Media 上传链路可能出现哪些部分失败

### 14.1 数据库已保存，预签名 URL 没返回

结果：

```text
数据库多了一条 PENDING 记录
OSS 里还没有文件
```

处理：

```text
前端重新申请
定时任务清理旧 PENDING
```

---

### 14.2 URL 已返回，但前端没有上传

结果仍然只是：

```text
一条 PENDING 记录
```

上传 URL 很快过期，定时清理即可。

---

### 14.3 文件已上传，但前端没有 confirm

结果：

```text
数据库是 PENDING
OSS 中存在孤立对象
```

定时任务扫描超时 PENDING 时：

```text
检查对应 Bucket
删除 OSS 对象
清理或标记资产记录
```

清理时间应该晚于上传 URL TTL，并保留合理宽限时间，避免误删仍在上传中的文件。

---

### 14.4 confirm 成功，但响应丢失

前端可以再次调用 confirm。

当前逻辑发现资产已经是 ACTIVE 时直接返回，因此 confirm 天然适合幂等。

---

### 14.5 用户重复点击上传

会产生多个不同 assetId。

最终业务服务只绑定其中一个，其他未使用资产可以通过清理策略回收。

这会产生少量数据库和 OSS 成本，但不会破坏订单、库存或资金正确性。

---

## 15. 为什么 Order 下单却需要复杂 TCC

Order 下单不是单纯创建一条订单记录。

它通常同时涉及：

```text
创建订单
锁定库存
占用活动限额
占用拼团位置
占用优惠券
后续关联支付
```

这些资源具有三个关键特点。

### 15.1 资源稀缺

库存被一个请求锁住以后，其他用户就不能再买。

Media 多产生一个 PENDING 记录，不会阻止其他用户上传。

---

### 15.2 重复执行有真实业务代价

重复下单可能导致：

```text
两个订单
两次库存锁定
两次优惠券占用
两个拼团席位
```

而 Media 重复申请只会产生两个互不覆盖的候选资产。

---

### 15.3 跨上下文结果必须协调

订单创建成功但库存没锁住，不是一个可长期接受的业务状态。

库存锁住但订单创建失败，也不能一直占用资源。

所以 Order 需要：

```text
业务幂等号
TRY 资源预留
CONFIRM 确认
CANCEL 补偿
状态机
超时任务
重试和对账
```

Media 不需要把：

```text
数据库插入
OSS 预签名
前端 PUT
OSS HEAD
```

强行塞进一个分布式事务。

因为前端上传本身就是一个跨时间、可中断的过程，不可能被一个数据库事务包住。

更合理的模型就是：

```text
本地事务保存 PENDING
前端异步直传 OSS
confirm 激活
超时清理
```

本质区别可以概括为：

```text
Order 的中间状态会占用稀缺资源并影响其他业务主体。
Media 的中间状态主要形成可回收的垃圾数据和少量存储成本。
```

因此 Media 不使用 TCC 不是降低可靠性要求，而是选择了与失败代价相匹配的可靠性方案。

---

## 16. Media 真正需要的可靠性措施

不使用 TCC 不等于什么都不做。

Media 仍然需要：

```text
1. createUpload 使用本地事务保存 PENDING。
2. uploadUrl 保持短期有效。
3. objectKey 使用 UUID，禁止覆盖已有对象。
4. confirmUpload 校验 OSS 真实元数据。
5. confirmUpload 保持幂等。
6. deleteAsset 保持幂等。
7. 定时清理长时间未 ACTIVE 的资产和孤立 OSS 对象。
8. 对用户申请上传做频率限制和容量限制。
9. 对私有下载 URL 使用较短 TTL。
10. 不记录完整预签名 URL 和密钥。
```

后续还可以增加：

```text
文件内容嗅探
图片尺寸校验
病毒扫描
图片压缩与裁剪
PENDING 清理任务
审计日志
业务服务委托访问私有资源
```

这些措施比给 Media 强行上 TCC 更有实际价值。

---

## 17. 当前项目的最终落地

### OSS

```text
Region：cn-beijing
Endpoint：https://oss-cn-beijing.aliyuncs.com
公共 Bucket：gbm-media-public
私有 Bucket：gbm-media-private
```

### URL 时效

```text
上传 PUT URL：默认 10 分钟
私有 GET URL：默认 5 分钟
```

### 资源规则

```text
AVATAR          → PUBLIC  → gbm-media-public
PRODUCT_IMAGE   → PUBLIC  → gbm-media-public
REFUND_EVIDENCE → PRIVATE → gbm-media-private
```

### 公共资源

```text
业务服务保存 assetId + publicUrl
查询时直接返回 publicUrl
不让 Media 进入高频读链路
```

### 私有资源

```text
业务服务只保存 assetId
每次访问先做业务鉴权
再由 Media 生成临时 GET URL
临时 URL 不入库
```

### 上传可靠性

```text
PENDING 状态 + 幂等 confirm + 超时清理
不使用 TCC
```

公共 Bucket 和私有 Bucket 的真实链路都已经验证：

```text
预签名 PUT
curl 直传
OSS HEAD 元数据确认
ACTIVE 激活
公共稳定 URL
私有临时 GET URL
私有下载内容比对
```

---

## 18. 最后形成的认知

Media 这个上下文真正复杂的地方，不是调用几次 OSS SDK。

真正的复杂度是先回答清楚：

```text
项目里到底有哪些资源
每种资源为什么存在
谁拥有它
它应该公开还是私有
业务服务保存 URL 还是 assetId
访问权限由谁判断
失败以后需要补偿，还是只需要清理
```

这些问题梳理清楚以后，代码反而很直接：

```text
usage 决定规则
scope 决定 Bucket
PENDING 表达未确认
ACTIVE 表达可使用
publicUrl 服务公开读
临时签名服务私有读
定时任务回收失败过程留下的垃圾
```

所以 Media 的价值不是“帮其他服务上传图片”。

它真正统一的是：

```text
文件资产的身份
存储位置
上传规则
访问边界
生命周期
```

这才是它作为独立限界上下文存在的意义。
