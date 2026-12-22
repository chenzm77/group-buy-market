package route

import (
	"fmt"
	"net"
	"net/http"
	"net/url"
	"regexp"
	"strings"
)

var (
	hostLabel = regexp.MustCompile(`^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$`)
	literal   = regexp.MustCompile(`^[a-zA-Z0-9._~-]+$`)
	parameter = regexp.MustCompile(`^\{[A-Za-z_][A-Za-z0-9_]*\}$`)
)

func validatePattern(key Key) error {
	if key.Host != "" {
		for _, label := range strings.Split(key.Host, ".") {
			if len(key.Host) > 253 || !hostLabel.MatchString(label) {
				return fmt.Errorf("host 需要小写域名且不含端口: %q", key.Host)
			}
		}
	}
	if key.Path == "/" {
		return nil
	}
	if !strings.HasPrefix(key.Path, "/") {
		return fmt.Errorf("路径必须以 / 开头")
	}
	names := map[string]bool{}
	parts := strings.Split(key.Path[1:], "/")
	for i, p := range parts {
		switch {
		case p == "**" && i == len(parts)-1:
		case parameter.MatchString(p) && !names[p]:
			names[p] = true
		case p != "." && p != ".." && literal.MatchString(p):
		default:
			return fmt.Errorf("无效或重复的路径段 %q: %s", p, key.Path)
		}
	}
	return nil
}

func dynamic(path string) bool { return strings.ContainsAny(path, "{*") }

// 动态路径只用于 HTTP。上游显式声明同名参数和末尾 **，可去掉或替换固定前缀。
func validateRewrite(r Route) error {
	if !dynamic(r.Path) && (r.Backend.HTTP == nil || !strings.ContainsAny(r.Backend.HTTP.Path, "{}*")) {
		return nil
	}
	if r.Backend.HTTP == nil {
		return fmt.Errorf("动态路径仅适用于 HTTP 后端")
	}
	target := r.Backend.HTTP.Path
	if err := validatePattern(Key{Path: target}); err != nil {
		return err
	}
	variables := func(s string) map[string]bool {
		v := map[string]bool{}
		for _, seg := range strings.Split(s, "/") {
			if seg == "**" || parameter.MatchString(seg) {
				v[seg] = true
			}
		}
		return v
	}
	from, to := variables(r.Path), variables(target)
	if len(from) != len(to) {
		return fmt.Errorf("上游路径必须保留全部路径参数和 **")
	}
	for name := range from {
		if !to[name] {
			return fmt.Errorf("上游路径缺少 %s", name)
		}
	}
	return nil
}

// 固定地址保留原始转义，动态地址只替换已经匹配的完整段。
func CompileRewrite(r Route) (func(string) (string, string), error) {
	if err := validateRewrite(r); err != nil {
		return nil, err
	}
	target := r.Backend.HTTP.Path
	if !dynamic(r.Path) {
		u, err := url.ParseRequestURI(target)
		if err != nil {
			return nil, err
		}
		return func(string) (string, string) { return u.Path, u.RawPath }, nil
	}
	positions := map[string]int{}
	for i, s := range strings.Split(r.Path, "/") {
		if dynamic(s) {
			positions[s] = i
		}
	}
	segments := strings.Split(target, "/")
	return func(path string) (string, string) {
		parts := strings.Split(path, "/")
		var b strings.Builder
		for _, seg := range segments[1:] {
			if index, ok := positions[seg]; ok {
				if index >= len(parts) {
					continue
				}
				if seg == "**" {
					seg = strings.Join(parts[index:], "/")
				} else {
					seg = parts[index]
				}
			}
			b.WriteByte('/')
			b.WriteString(seg)
		}
		if b.Len() == 0 {
			return "/", ""
		}
		return b.String(), ""
	}, nil
}

type pathNode struct {
	fixed       map[string]*pathNode
	param       *pathNode
	end, prefix *Key
}
type authority struct{ host, method string }
type patternIndex map[authority]*pathNode

// 动态路径只在快照编译时建树。相同结构不同变量名会造成选版歧义。
func indexPatterns(entries map[Key]*targetSelection) (patternIndex, error) {
	roots := patternIndex{}
	for key := range entries {
		if !dynamic(key.Path) {
			continue
		}
		a := authority{key.Host, key.Method}
		if roots[a] == nil {
			roots[a] = &pathNode{}
		}
		node := roots[a]
		for _, seg := range strings.Split(key.Path[1:], "/") {
			if seg == "**" {
				break
			}
			if parameter.MatchString(seg) {
				if node.param == nil {
					node.param = &pathNode{}
				}
				node = node.param
			} else {
				if node.fixed == nil {
					node.fixed = map[string]*pathNode{}
				}
				if node.fixed[seg] == nil {
					node.fixed[seg] = &pathNode{}
				}
				node = node.fixed[seg]
			}
		}
		slot := &node.end
		if strings.HasSuffix(key.Path, "/**") {
			slot = &node.prefix
		}
		if *slot != nil {
			return nil, fmt.Errorf("路由模式冲突: %s 与 %s", (*slot).Path, key.Path)
		}
		*slot = &key
	}
	return roots, nil
}

func (n *pathNode) match(parts []string) *Key {
	if n == nil {
		return nil
	}
	if len(parts) == 0 {
		if n.end != nil {
			return n.end
		}
	} else {
		if k := n.fixed[parts[0]].match(parts[1:]); k != nil {
			return k
		}
		if parts[0] != "" {
			if k := n.param.match(parts[1:]); k != nil {
				return k
			}
		}
	}
	return n.prefix
}

func (router *Router) MatchHost(host, method, path string) (VersionSelector, bool) {
	if strings.Contains(host, ":") {
		if name, _, err := net.SplitHostPort(host); err == nil {
			host = name
		}
	}
	host = strings.ToLower(strings.TrimSuffix(host, "."))
	current := router.current.Load()
	for {
		key := Key{host, method, path}
		if target := current.entries[key]; target != nil && !dynamic(path) {
			return entrySelector{key, target}, true
		}
		if root := current.patterns[authority{host, method}]; root != nil {
			parts := strings.Split(strings.TrimPrefix(path, "/"), "/")
			if matched := root.match(parts); matched != nil {
				return entrySelector{*matched, current.entries[*matched]}, true
			}
		}
		if host == "" {
			break
		}
		host = ""
	}
	return nil, false
}

// 匹配与转发采用同一层解码，拒绝会改变路径分段或触发上游路径清理的请求。
func (router *Router) MatchRequest(r *http.Request) (VersionSelector, bool) {
	p := r.URL.Path
	if !strings.HasPrefix(p, "/") || strings.Contains(p, "//") || strings.ContainsAny(p, "\\\x00\r\n%") ||
		strings.Contains(strings.ToLower(r.URL.RawPath), "%2f") {
		return nil, false
	}
	for seg := range strings.SplitSeq(p, "/") {
		if seg == "." || seg == ".." {
			return nil, false
		}
	}
	return router.MatchHost(r.Host, r.Method, p)
}
