# -*- coding: utf-8 -*-
"""
group-buy-market MQ 契约 + 代码一致性校验（无第三方依赖）。

用法：python contracts/mq/check.py
退出码：0 = 全部通过；非 0 = 有违反项（并打印清单）。

检查项：
  1. 每个 messageType 的 AsyncAPI 活跃引用都有 Schema、内嵌样例、producer、consumer；
  2. Schema 目录只包含 AsyncAPI 引用的现行文件，$id 与文件路径一致，x-consumers 与代码消费者组一致；
  3. Topic/Tag/messageType 与 asyncapi 注册表一致；
  4. 所有 @RocketMQMessageListener 均有非 '*' 的 selectorExpression；
  5. 不存在 RocketMQListener<Object> / RocketMQListener<Map>；
  6. MQ send 载荷类名不以 DTO 结尾、不属 domain.event（跨服务 domain event 直发不允许）。
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
JAVA_DIR = os.path.join(ROOT, "group-buy-market-*")

# ------------------------------------------------------------------ 注册表
def load_topics(problems):
    """从本项目固定格式的 AsyncAPI channels 读取每个 Tag 对应的真实 Topic。"""
    with open(os.path.join(HERE, "asyncapi.yaml"), encoding="utf-8") as f:
        channels = f.read().partition("channels:\n")[2].partition("components:\n")[0]
    topics = {}
    for name, block in re.findall(r"^  (\S+):\n(.*?)(?=^  \S|\Z)", channels, re.M | re.S):
        if not re.fullmatch(r"[a-z0-9-]+-(?:event|command)-topic", name):
            problems.append("[contract] invalid topic name: %s" % name)
        if 'summary: "%s"' % name not in block:
            problems.append("[contract] topic summary mismatch: %s" % name)
        for tag in re.findall(r"^ +x-tag: (\w+)$", block, re.M):
            if tag in topics:
                problems.append("[contract] duplicate tag: %s" % tag)
            topics[tag] = name
    return topics


def load_registry():
    reg = {}
    with open(os.path.join(HERE, "asyncapi.yaml"), encoding="utf-8") as f:
        yaml = f.read()
    # 从 components.schemas 提取全部 messageType
    m = re.search(r"components:\n\s+schemas:\n(.*)", yaml, re.S)
    if not m:
        return reg
    for name, ref in re.findall(
            r'^\s{4}([A-Za-z]+):\s*\n\s{6}\$ref:\s*["\']([^"\']+)["\']',
            m.group(1), re.M):
        reg[name] = ref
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


def literal_value(expr):
    if not expr:
        return None
    expr = expr.strip()
    if len(expr) >= 2 and expr[0] == expr[-1] == '"':
        return expr[1:-1]
    return None


def matches_json_type(value, expected):
    types = expected if isinstance(expected, list) else [expected]
    for t in types:
        if t == "null" and value is None:
            return True
        if t == "integer" and isinstance(value, int) and not isinstance(value, bool):
            return True
        if t == "number" and isinstance(value, (int, float)) and not isinstance(value, bool):
            return True
        if t == "string" and isinstance(value, str):
            return True
        if t == "boolean" and isinstance(value, bool):
            return True
        if t == "array" and isinstance(value, list):
            return True
        if t == "object" and isinstance(value, dict):
            return True
    return False


def validate_embedded_example(message_type, schema, problems):
    examples = schema.get("examples") or []
    if not examples or not isinstance(examples[0], dict):
        problems.append("[contract] embedded payload example missing: %s" % message_type)
        return
    example = examples[0]
    for field in schema.get("required", []):
        if field not in example:
            problems.append("[contract] example missing required field %s.%s" % (message_type, field))
    for field, value in example.items():
        prop = schema.get("properties", {}).get(field)
        if prop and not matches_json_type(value, prop.get("type")):
            problems.append("[contract] example type mismatch %s.%s" % (message_type, field))


def main():
    problems = []
    reg = load_registry()
    topics = load_topics(problems)
    if set(topics) != set(reg):
        problems.append("[contract] channel tags differ from schemas: %s" % sorted(set(topics) ^ set(reg)))
    if not reg:
        problems.append("asyncapi.yaml 无法解析出 messageType 注册表")
        reg = {}

    referenced_files = {os.path.normpath(os.path.join(HERE, ref)) for ref in reg.values()}
    schema_files = set(list_files(os.path.join(HERE, "schema", "**", "*.json")))
    for path in sorted(schema_files - referenced_files):
        problems.append("[contract] schema not referenced by asyncapi.yaml: %s" % os.path.relpath(path, HERE))

    # 1-2. 只认 AsyncAPI components 当前指向的版本，避免“目录里随便有个旧 Schema”也通过。
    active_schemas = {}
    for t, ref in sorted(reg.items()):
        schema_file = os.path.normpath(os.path.join(HERE, ref))
        if not os.path.exists(schema_file):
            problems.append("[contract] active schema missing: %s -> %s" % (t, ref))
            continue
        try:
            with open(schema_file, encoding="utf-8") as fh:
                schema = json.load(fh)
        except (OSError, ValueError) as e:
            problems.append("[contract] invalid schema json: %s (%s)" % (ref, e))
            continue
        active_schemas[t] = schema
        expected_id = "contracts/mq/" + ref.replace("\\", "/")
        if schema.get("$id") != expected_id:
            problems.append("[contract] $id mismatch: %s expected=%s actual=%s"
                            % (t, expected_id, schema.get("$id")))
        if schema.get("title") != t:
            problems.append("[contract] title mismatch: %s" % t)
        if not schema.get("x-producer"):
            problems.append("[contract] x-producer missing: %s" % t)
        if not schema.get("x-consumers"):
            problems.append("[contract] x-consumers missing: %s" % t)
        validate_embedded_example(t, schema, problems)

    # 检查生产者和消费者使用的 Topic 字面量，包括 Constants.MqTopic 中的定义。
    files = scan_java_files()
    names = set(topics.values())
    constants = {}
    for f in files:
        if "/src/main/" not in f.replace(os.sep, "/"):
            continue
        with open(f, encoding="utf-8") as fh:
            src = fh.read()
        if os.path.basename(f) == "Constants.java":
            service = os.path.relpath(f, ROOT).split(os.sep)[0]
            for field, value in re.findall(r'String\s+(\w+_(?:EVENT|COMMAND))\s*=\s*"([^"]+)"', src):
                constants[service, field] = value
        for name in re.findall(r'"([\w.-]+[.-](?:event|command)[.-]topic)"', src):
            if name not in names:
                problems.append("[topic] unregistered %s in %s" % (name, os.path.relpath(f, ROOT)))

    # 2-4. 扫描 Java listener
    listener_seen = {}
    for f in files:
        with open(f, encoding="utf-8", errors="replace") as fh:
            src = fh.read()
        for m in LISTENER_RE.finditer(src):
            body = m.group(1)
            topic = attr(body, "topic")
            tag_expr = attr(body, "selectorExpression")
            tag = tag_value(tag_expr)
            actual = literal_value(topic)
            if topic and topic.startswith("Constants.MqTopic."):
                service = os.path.relpath(f, ROOT).split(os.sep)[0]
                actual = constants.get((service, topic.split(".")[-1]))
            if not actual or actual != topics.get(tag):
                problems.append("[listener] topic mismatch %s: expected=%s actual=%s"
                                % (os.path.relpath(f, ROOT), topics.get(tag), actual))
            cg = attr(body, "consumerGroup")
            consumer_group = literal_value(cg)
            # 3. 必须有非 '*' Tag（字面量或常量表达式均可）
            if not tag or tag == "*":
                problems.append("[listener] no precise Tag: %s (topic=%s cg=%s)"
                                % (os.path.relpath(f, ROOT), topic, cg))
            # 4. Object / Map listener
            if re.search(r"implements\s+RocketMQListener<\s*Object\s*>", src) or \
               re.search(r"implements\s+RocketMQListener<\s*Map\s*>", src):
                problems.append("[listener] Object/Map listener: %s" % os.path.relpath(f, ROOT))
            if tag:
                listener_seen.setdefault(tag, set())
                if consumer_group:
                    listener_seen[tag].add(consumer_group)

    # 2. messageType 与 Tag 一致性：注册表中每条消息至少一个消费方
    for t in sorted(reg):
        if t not in listener_seen:
            problems.append("[consumer] messageType without consumer listener: %s" % t)
        schema_consumers = set(active_schemas.get(t, {}).get("x-consumers") or [])
        code_consumers = listener_seen.get(t, set())
        if schema_consumers and code_consumers and schema_consumers != code_consumers:
            problems.append("[consumer] x-consumers mismatch %s: schema=%s code=%s"
                            % (t, sorted(schema_consumers), sorted(code_consumers)))

    # 5. MQ send 载荷不得是 DTO / domain.event
    dto_pat = re.compile(r"new\s+(\w*DTO\w*)\(|\.build\(\).*?(\w*DTO\w*)", re.S)
    for f in files:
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
    print("MQ contract check OK: %d topics, %d messageTypes, all listeners precise-tag."
          % (len(names), len(reg)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
