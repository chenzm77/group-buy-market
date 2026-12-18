// Test-only local refund responder. No external listener is published by Compose.
package main

import (
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"fmt"
	"net/http"
	"os"
	"sync"
	"time"
)

func main() {
	b, err := os.ReadFile("/lab/key.pem")
	if err != nil {
		panic(err)
	}
	block, _ := pem.Decode(b)
	key, err := x509.ParsePKCS8PrivateKey(block.Bytes)
	if err != nil {
		panic(err)
	}
	var refunded sync.Map
	http.HandleFunc("/pay", func(w http.ResponseWriter, r *http.Request) {
		var p map[string]string
		method := r.FormValue("method")
		if json.Unmarshal([]byte(r.FormValue("biz_content")), &p) != nil || p["out_trade_no"] == "" || p["out_request_no"] == "" {
			http.Error(w, "invalid test operation", 400)
			return
		}
		id := p["out_trade_no"] + "/" + p["out_request_no"]
		name := "alipay_trade_refund_response"
		result := map[string]string{"code": "10000", "msg": "Success", "out_trade_no": p["out_trade_no"], "out_request_no": p["out_request_no"], "gmt_refund_pay": time.Now().UTC().Add(8 * time.Hour).Format("2006-01-02 15:04:05")}
		switch method {
		case "alipay.trade.fastpay.refund.query":
			name = "alipay_trade_fastpay_refund_query_response"
			if amount, ok := refunded.Load(id); ok {
				result["refund_status"] = "REFUND_SUCCESS"
				result["refund_amount"] = amount.(string)
			}
		case "alipay.trade.refund":
			amount, _ := refunded.LoadOrStore(id, p["refund_amount"])
			result["fund_change"] = "Y"
			result["refund_fee"] = amount.(string)
		default:
			http.Error(w, "unsupported test operation", 400)
			return
		}
		resp, _ := json.Marshal(result)
		h := sha256.Sum256(resp)
		sig, err := rsa.SignPKCS1v15(rand.Reader, key.(*rsa.PrivateKey), crypto.SHA256, h[:])
		if err != nil {
			panic(err)
		}
		w.Header().Set("Content-Type", "application/json;charset=UTF-8")
		fmt.Fprintf(w, `{"%s":%s,"sign":"%s"}`, name, resp, base64.StdEncoding.EncodeToString(sig))
	})
	panic(http.ListenAndServe(":9010", nil))
}
