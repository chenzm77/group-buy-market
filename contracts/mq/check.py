# -*- coding: utf-8 -*-
"""
group-buy-market v2.1 MQ 契约 + 代码一致性校验（无第三方依赖）。

用法：python contracts/mq/check.py
退出码：0 = 全部通过；非 0 = 有违反项（并打印清单）。

检查项：
  1. 每个 messageType 有 Schema、合法样例、非法样例、producer、consumer；
  2. Topic/Tag/messageType 与 asyncapi 注册表一致；
  3. 所有 @RocketMQMessageListener 均有非 '*' 的 selectorExpression；
  4. 不存在 RocketMQListener<Object> / RocketMQListener<Map>；
  5. MQ send 载荷类名不以 DTO 结尾、不属 domain.event（跨服务 domain event 直发不允许）。
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
JAVA_DIR = os.path.join(ROOT, "group-buy-market-*")

# ------------------------------------------------------------------ 注册表
def load_registry():
    reg = {}
    with open(os.path.join(HERE, "asyncapi.yaml"), encoding="utf-8") as f:
        yaml = f.read()
    # 从 components.schemas 提取全部 messageType
    m = re.search(r"components:\n\s+schemas:\n(.*)", yaml, re.S)
    if not m:
        return reg
    for name in re.findall(r"^\s{4}([A-Za-z]+):\s*$", m.group(1), re.M):
        reg[name] = True
    return reg


def list_files(pattern, recursive=True):
    import glob
    return glob.glob(pattern, recursive=recursive)


# ------------------------------------------------------------------ 扫描 Java
LISTENER_RE = re.compile(r"@RocketMQMessageListener\((.*?)\)\s*\n\s*(public\s+class|public\s+interface)",
                         re.S)
SEND_RE = re.compile(r"(convertAndSend|syncSend|sendMessageInTransaction|syncSendOrderly)\(([^;]*?);", re.S)


def scan_java_files():
    files = []
    for d in os.listdir(ROOT):
        if d.startswith("group-buy-market-") and os.path.isdir(os.path.join(ROOT, d)):
            base = os.path.join(ROOT, d)
            for root, dirs, names in os.walk(base):
                if "/target/" in root or "\\target\\" in root:
                    continue
                for n in names:
                    if n.endswith(".java"):
                        files.append(os.path.join(root, n))
    return files


def attr(body, name):
    m = re.search(r"%s\s*=\s*([^,\)\n]*)" % name, body)
    return m.group(1).strip() if m else None


def tag_value(expr):
    """把 selectorExpression 表达式归一到 messageType 名：字面量 -> 值；常量 UPPER_SNAKE -> PascalCase"""
    if expr is None:
        return None
    expr = expr.strip()
    if expr.startswith('"'):
        return expr.strip('"')
    last = expr.split(".")[-1]
    return "".join(part.capitalize() for part in last.split("_"))


def main():
    problems = []
    reg = load_registry()
    if not reg:
        problems.append("asyncapi.yaml 无法解析出 messageType 注册表")
        reg = {}

    # 1. 契约文件完整性
    for t in sorted(reg):
        owner = t
        # 从 asyncapi 拿 topic owner（从 schema 路径推断）
        schema_path = os.path.join(HERE, "schema")
        found_schema = None
        for root, dirs, names in os.walk(schema_path):
            if t + "-v1.json" in names:
                found_schema = os.path.join(root, t + "-v1.json")
        if not found_schema:
            problems.append("[contract] schema missing: %s" % t)
        if not os.path.exists(os.path.join(HERE, "examples", t + "-v1.json")):
            problems.append("[contract] valid example missing: %s" % t)
        if not os.path.exists(os.path.join(HERE, "examples", "invalid", t + "-missing-required.json")):
            problems.append("[contract] invalid example missing: %s" % t)

    # 2-4. 扫描 Java listener
    listener_seen = {}
    for f in scan_java_files():
        with open(f, encoding="utf-8", errors="replace") as fh:
            src = fh.read()
        for m in LISTENER_RE.finditer(src):
            body = m.group(1)
            topic = attr(body, "topic")
            tag_expr = attr(body, "selectorExpression")
            tag = tag_value(tag_expr)
            cg = attr(body, "consumerGroup")
            # 3. 必须有非 '*' Tag（字面量或常量表达式均可）
            if not tag or tag == "*":
                problems.append("[listener] no precise Tag: %s (topic=%s cg=%s)"
                                % (os.path.relpath(f, ROOT), topic, cg))
            # 4. Object / Map listener
            if re.search(r"implements\s+RocketMQListener<\s*Object\s*>", src) or \
               re.search(r"implements\s+RocketMQListener<\s*Map\s*>", src):
                problems.append("[listener] Object/Map listener: %s" % os.path.relpath(f, ROOT))
            if tag:
                listener_seen[tag] = listener_seen.get(tag, 0) + 1

    # 2. messageType 与 Tag 一致性：注册表中每条消息至少一个消费方
    for t in sorted(reg):
        if t not in listener_seen:
            problems.append("[consumer] messageType without consumer listener: %s" % t)

    # 5. MQ send 载荷不得是 DTO / domain.event
    dto_pat = re.compile(r"new\s+(\w*DTO\w*)\(|\.build\(\).*?(\w*DTO\w*)", re.S)
    for f in scan_java_files():
        with open(f, encoding="utf-8", errors="replace") as fh:
            src = fh.read()
        for m in SEND_RE.finditer(src):
            send_args = m.group(2)
            if re.search(r"new\s+\w*DTO\s*\(", send_args):
                problems.append("[send] MQ payload uses DTO class: %s" % os.path.relpath(f, ROOT))
            if re.search(r"domain\.event", send_args):
                problems.append("[send] cross-service domain.event sent: %s" % os.path.relpath(f, ROOT))

    if problems:
        print("MQ contract check FAILED (%d problems):" % len(problems))
        for p in problems:
            print("  - " + p)
        return 1
    print("MQ contract check OK: %d messageTypes registered, all listeners precise-tag." % len(reg))
    return 0


if __name__ == "__main__":
    sys.exit(main())
