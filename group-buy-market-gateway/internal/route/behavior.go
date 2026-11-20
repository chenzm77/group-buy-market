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

func CloneRoute(route Route) Route {
	if route.Backend.Dubbo != nil {
		dubboBackend := *route.Backend.Dubbo
		dubboBackend.ParameterTypes = slices.Clone(dubboBackend.ParameterTypes)
		route.Backend.Dubbo = &dubboBackend
	}
	if route.Backend.HTTP != nil {
		httpBackend := *route.Backend.HTTP
		route.Backend.HTTP = &httpBackend
	}
	cloneComponents := func(components []Component) []Component {
		clonedComponents := slices.Clone(components)
		for i := range clonedComponents {
			clonedComponents[i].Config = slices.Clone(clonedComponents[i].Config)
		}
		return clonedComponents
	}
	route.Behavior.AfterAuthorize = cloneComponents(route.Behavior.AfterAuthorize)
	route.Behavior.BeforeInvoke = cloneComponents(route.Behavior.BeforeInvoke)
	route.Behavior.ResponsePlugins = cloneComponents(route.Behavior.ResponsePlugins)
	return route
}
