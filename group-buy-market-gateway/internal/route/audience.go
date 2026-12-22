package route

import (
	"math/rand/v2"
	"net"
	"net/http"
	"regexp"
	"strings"
)

var fieldName = regexp.MustCompile(`^[A-Za-z0-9_-]{1,128}$`)

func ValidFieldName(name string) bool { return fieldName.MatchString(name) }

// RequestValue 供分桶与限流共用。直连地址不采信客户端提供的转发头。
// header 和 cookie 只是客户端提供的分组依据，绝不能作为认证结果。
func RequestValue(r *http.Request, source, name string) string {
	var v string
	switch source {
	case "ip":
		host, _, err := net.SplitHostPort(r.RemoteAddr)
		if err != nil {
			host = r.RemoteAddr
		}
		if ip := net.ParseIP(host); ip != nil {
			return ip.String()
		}
	case "header":
		if vs := r.Header.Values(name); len(vs) == 1 {
			v = vs[0]
		}
	case "cookie":
		if cs := r.CookiesNamed(name); len(cs) == 1 {
			v = cs[0].Value
		}
	}
	if len(v) > 4096 {
		return ""
	}
	return strings.TrimSpace(v)
}

func (c *RouteCanary) matchesRequest(key string, id int64, r *http.Request) bool {
	if c == nil {
		return false
	}
	if c.BucketBy == "" || c.BucketBy == "user" {
		return c.matches(key, id)
	}
	if r == nil || c.Percentage == 0 {
		return false
	}
	if c.BucketBy == "request" {
		return rand.IntN(100) < c.Percentage
	}
	v := RequestValue(r, c.BucketBy, c.BucketName)
	return v != "" && c.inBucket(key, v)
}

// EntryInfo 元数据来自同一快照。遥测使用路由模板，避免动态 ID 导致高基数。
func EntryInfo(v VersionSelector, r *http.Request) (path string, canary bool, vary string) {
	entry, ok := v.(entrySelector)
	if !ok {
		return r.URL.Path, v.NeedsIdentity(), ""
	}
	c := entry.selection.canary
	if c == nil || c.Percentage == 0 && len(c.UserIDs) == 0 {
		return entry.key.Path, false, ""
	}
	switch c.BucketBy {
	case "header":
		vary = c.BucketName
	case "cookie":
		vary = "Cookie"
	}
	return entry.key.Path, true, vary
}

func DispatchRequest(v VersionSelector, id int64, r *http.Request) (Dispatch, bool) {
	return selectDispatch(v, id, r)
}
