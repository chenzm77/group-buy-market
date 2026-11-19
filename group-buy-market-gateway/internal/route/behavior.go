package route

import (
	"encoding/json"
	"slices"
)

// Behavior 只携带声明；网关在发布快照前将声明编译为处理函数。
type Behavior struct {
	RequestAdapter  string      `json:"requestAdapter"`
	ResponseAdapter string      `json:"responseAdapter"`
	ErrorAdapter    string      `json:"errorAdapter"`
	AfterAuthorize  []Component `json:"afterAuthorize"`
	BeforeInvoke    []Component `json:"beforeInvoke"`
	ResponsePlugins []Component `json:"response"`
}

type Component struct {
	Name   string          `json:"name"`
	Config json.RawMessage `json:"config"`
}

func DefaultBehavior() Behavior {
	return Behavior{
		RequestAdapter:  "single-dto.v1",
		ResponseAdapter: "json.v1",
		ErrorAdapter:    "json-error.v1",
		AfterAuthorize:  []Component{},
		BeforeInvoke:    []Component{},
		ResponsePlugins: []Component{},
	}
}

func CloneRoute(r Route) Route {
	if r.Backend.Dubbo != nil {
		d := *r.Backend.Dubbo
		d.ParameterTypes = slices.Clone(d.ParameterTypes)
		r.Backend.Dubbo = &d
	}
	if r.Backend.HTTP != nil {
		h := *r.Backend.HTTP
		r.Backend.HTTP = &h
	}
	clone := func(input []Component) []Component {
		out := slices.Clone(input)
		for i := range out {
			out[i].Config = slices.Clone(out[i].Config)
		}
		return out
	}
	r.Behavior.AfterAuthorize = clone(r.Behavior.AfterAuthorize)
	r.Behavior.BeforeInvoke = clone(r.Behavior.BeforeInvoke)
	r.Behavior.ResponsePlugins = clone(r.Behavior.ResponsePlugins)
	return r
}
