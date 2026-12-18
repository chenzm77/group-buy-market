// Added only to the temporary Go test build by -overlay.
package route

func (r *Router) LoadBench(routes []Route) error {
	m := Manifest{SchemaVersion: 3, ServiceName: "goods-benchmark", ServiceVersion: "1.0.0", Routes: routes}
	key := manifestDataID(m.ServiceName, m.ServiceVersion)
	return r.replace(Catalog{SchemaVersion: 1, DataIDs: []string{key}}, map[string]Manifest{key: m},
		Traffic{SchemaVersion: 1, Services: map[string]ServiceTrafficPolicy{m.ServiceName: {DefaultVersion: m.ServiceVersion}}})
}
