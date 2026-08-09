# group-buy-market MQ 契约目录

v2.1 目标态 **13 Topic / 33 messageType** 的正式集成契约。契约原则见
`group-buy-market-v2.1-MQ通信与契约全景.md`（Schema 强契约 + Java 弱耦合）。

## 目录结构

```
contracts/mq/
├─ asyncapi.yaml                          # 13 Topic / 33 messageType 拓扑注册表
├─ generate.py                            # 契约生成器（幂等，可重复运行）
├─ README.md
├─ schema/
│  ├─ common/message-envelope-v1.json     # 统一信封 Schema
│  └─ {owner}/*-v1.json                   # 33 个消息 payload Schema（owner = topic 前缀）
└─ examples/
   ├─ {Type}-v1.json                      # 每条消息一个完整合法样例（含信封）
   └─ invalid/{Type}-missing-required.json # 必填字段缺失的非法样例
```

## 规则

- **信封**：`messageId / messageType / schemaVersion / source / occurredAt|requestedAt /
  traceId / businessKey / payload`。金额分、时间 epoch 毫秒；`messageType` 与 Tag 完全一致。
- **Event** 必填 `occurredAt`，`requestedAt` 为 null；**Command** 相反。
- `schemaVersion` 正整数；v2.1 全部为 1。破坏性变更必须升 version 并双写双读，禁止原地修改。
- 每条消息必须有：Schema + 合法样例 + 非法样例；producer 序列化与全部 consumer 反序列化
  必须能通过同一 Schema。

## 生成与校验

```bash
# 重新生成契约（幂等）
python contracts/mq/generate.py

# 契约 + 代码一致性校验（无 Python 三方依赖）
python contracts/mq/check.py
```

`check.py` 校验（对应当前 CI 应固化的检查项）：

1. 每个 messageType 有 Schema、合法样例、非法样例、producer、consumer；
2. 每条消息的 Topic/Tag/messageType 与 asyncapi 注册表一致；
3. 所有 `@RocketMQMessageListener` 均有非 `*` 的 `selectorExpression`；
4. 不存在 `RocketMQListener<Object>` / `RocketMQListener<Map>`；
5. MQ send 载荷类名不以 `DTO` 结尾、不属 `domain.event`（跨服务 domain event 直发不允许）。
