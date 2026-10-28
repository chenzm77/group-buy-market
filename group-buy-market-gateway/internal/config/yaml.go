package config

import (
	"fmt"
	"io"
	"os"
	"strings"

	"gopkg.in/yaml.v3"
)

// 这个文件只放 YAML 处理工具；阅读启动主线时，可以先看 config.go，再来看这里。
// parseYAML 先解析成 Map，因为多份配置合并前还不适合直接绑定 Config。
func parseYAML(content string) (map[string]any, error) {
	decoder := yaml.NewDecoder(strings.NewReader(content))
	var document map[string]any
	if err := decoder.Decode(&document); err != nil {
		return nil, err
	}
	if len(document) == 0 {
		return nil, fmt.Errorf("配置必须是非空 YAML 对象")
	}
	// 再读一次应该得到 EOF（输入结束）；否则说明还藏着第二份 YAML 文档。
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return nil, fmt.Errorf("每份配置只允许一个 YAML 文档")
	}
	return document, nil
}

// merge 修改 target，而不是返回另一张 Map。Go 的 Map 参数可以访问同一份底层数据。
// 例如 source 只覆盖 redis.port 时，target 中的 redis.host 仍然保留。
func merge(target, source map[string]any) {
	for key, value := range source {
		// value.(类型) 是类型断言；接两个返回值时，第二个 bool 表示是否匹配。
		// 此处不是强行转换：不是 Map 时，sourceIsMap 为 false，进入整体覆盖分支。
		sourceMap, sourceIsMap := value.(map[string]any)
		targetMap, targetIsMap := target[key].(map[string]any)
		if sourceIsMap && targetIsMap {
			merge(targetMap, sourceMap)
		} else {
			// 标量和列表整体覆盖，映射递归合并。
			target[key] = value
		}
	}
}

// expandValues 递归访问配置树：字符串替换占位符，Map/列表继续向下走，数字等保持原值。
func expandValues(value any) (any, error) {
	// type switch 按 any 内部的实际类型分支，每个 case 内 typed 都是对应的具体类型。
	switch typed := value.(type) {
	case string:
		return expandEnv(typed)
	case map[string]any:
		for key, child := range typed {
			expanded, err := expandValues(child)
			if err != nil {
				return nil, fmt.Errorf("配置项 %s: %w", key, err)
			}
			typed[key] = expanded
		}
	case []any:
		for index, child := range typed {
			expanded, err := expandValues(child)
			if err != nil {
				return nil, err
			}
			typed[index] = expanded
		}
	}
	return value, nil
}

// 支持现有配置的 ${ENV}、${ENV:default} 和嵌套默认值；不是 Spring 表达式引擎。
func expandEnv(value string) (string, error) {
	// Builder 用来逐段拼字符串。一次循环只处理一个最外层 ${...}。
	var result strings.Builder
	for {
		start := strings.Index(value, "${")
		if start < 0 {
			result.WriteString(value)
			return result.String(), nil
		}
		result.WriteString(value[:start])
		// 不能直接找第一个 }：${A:${B:default}} 中内层括号不代表外层结束。
		// depth 记录嵌套层数，回到 0 才找到当前占位符的结尾。
		end, depth := start+2, 1
		for ; end < len(value); end++ {
			if value[end] == '$' && end+1 < len(value) && value[end+1] == '{' {
				depth++
				end++
			} else if value[end] == '}' {
				depth--
				if depth == 0 {
					break
				}
			}
		}
		if depth != 0 {
			return "", fmt.Errorf("环境变量占位符缺少结束括号")
		}
		// 字符串 [start:end] 是左闭右开截取；Cut 只按第一个冒号分隔。
		// 因此默认值可以含 http://、host:port 等其他冒号。
		name, fallback, hasFallback := strings.Cut(value[start+2:end], ":")
		if name == "" || strings.ContainsAny(name, "${} \t\r\n") {
			return "", fmt.Errorf("环境变量名称无效")
		}
		// LookupEnv 区分“变量不存在”和“变量存在但值为空”；后者不会使用默认值。
		replacement, found := os.LookupEnv(name)
		if !found {
			if !hasFallback {
				return "", fmt.Errorf("未设置环境变量 %s", name)
			}
			var err error
			replacement, err = expandEnv(fallback)
			if err != nil {
				return "", err
			}
		}
		// 环境变量的内容是最终值，不再递归展开，避免意外解释密码。
		result.WriteString(replacement)
		// 前面的内容已经写进 result，下一轮只处理剩余后缀，避免重复扫描。
		value = value[end+1:]
	}
}
