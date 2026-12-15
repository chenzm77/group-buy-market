package main

import (
	"context"
	"errors"
	"os"
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

type configStore map[string]string

func (s configStore) Get(id string) (string, error) { return s[id], nil }
func (s configStore) CompareAndPublish(id, old, next string) error {
	if s[id] != old {
		return errors.New("conflict")
	}
	s[id] = next
	return nil
}

func TestValidateAndPublish(t *testing.T) {
	raw, err := os.ReadFile("../../testdata/contracts/schema3-http.json")
	if err != nil {
		t.Fatal(err)
	}
	const id = "demo-http-gateway-api-2.0.0.json"
	const current = `{"schemaVersion":2,"services":{}}`
	const next = `{"schemaVersion":2,"services":{"demo-http":{"defaultVersion":"2.0.0"}}}`
	for _, mode := range []string{"dry-run", "publish", "stale", "unavailable", "catalog-changed", "conflict", "missing"} {
		t.Run(mode, func(t *testing.T) {
			store := configStore{"traffic": current, "catalog": `{"schemaVersion":2,"dataIds":["demo-http-gateway-api-2.0.0.json"]}`, id: string(raw)}
			expected, want := route.TrafficDigest(current), current
			switch mode {
			case "dry-run":
				expected = ""
			case "publish":
				want = next
			case "stale":
				expected = "wrong"
			case "missing":
				delete(store, id)
			case "conflict":
				want = "other"
			}
			err := validateAndPublish(context.Background(), store, config.Bootstrap{TrafficDataID: "traffic", CatalogDataID: "catalog"}, next, expected, nil, func(ctx context.Context, m route.Manifest) error {
				switch mode {
				case "unavailable":
					return errors.New("down")
				case "catalog-changed":
					store["catalog"] += " "
				case "conflict":
					store["traffic"] = "other"
				}
				return nil
			})
			if (err == nil) != (mode == "dry-run" || mode == "publish") || store["traffic"] != want {
				t.Fatalf("traffic=%s err=%v", store["traffic"], err)
			}
		})
	}
}
