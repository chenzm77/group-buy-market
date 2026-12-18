// Independent closed-loop HTTP driver. Only uses loopback servers created by this process.
package main

import (
	"fmt"
	"io"
	"math"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

var client = &http.Client{Transport: &http.Transport{MaxIdleConns: 256, MaxIdleConnsPerHost: 128, DisableCompression: true}, Timeout: 5 * time.Second}
var dir = os.Getenv("BENCH_CONTROL")
var output = os.Getenv("BENCH_RESULTS")
var serverURL, statsURL, backend string

func must(e error) {
	if e != nil {
		panic(e)
	}
}
func stats() (cpu, alloc, gc, heap int64) {
	res, e := client.Get(statsURL)
	must(e)
	defer res.Body.Close()
	_, e = fmt.Fscan(res.Body, &cpu, &alloc, &gc, &heap)
	must(e)
	return
}
func query(mode string, n int) (int, string) {
	id := strconv.Itoa(n%100 + 1)
	url := serverURL + "/api/" + mode
	if mode == "direct" {
		url = backend + "/upstream"
	}
	req, err := http.NewRequest("GET", url+"?spuId="+id, nil)
	must(err)
	req.Header.Set("Cookie", "sessionId=bench"+id)
	res, e := client.Do(req)
	if e != nil {
		return -1, e.Error()
	}
	body, e := io.ReadAll(res.Body)
	res.Body.Close()
	if e != nil {
		return -1, e.Error()
	}
	if res.StatusCode == 200 && string(body) != `"ok-`+id+`"` {
		return -2, string(body)
	}
	return res.StatusCode, string(body)
}

type block struct {
	times    []int64
	failures int
	reason   string
}

func sample(w io.Writer, mode string, round, n int, d time.Duration) {
	var wg, ready sync.WaitGroup
	ready.Add(n)
	wg.Add(n)
	startGate := make(chan struct{})
	workers := make([]block, n)
	var until time.Time
	for i := 0; i < n; i++ {
		go func(k int) {
			defer wg.Done()
			b := &workers[k]
			ready.Done()
			<-startGate
			for j := k; time.Now().Before(until); j += n {
				begin := time.Now()
				status, body := query(mode, j)
				b.times = append(b.times, time.Since(begin).Nanoseconds())
				if status != 200 {
					b.failures++
					if b.reason == "" {
						b.reason = fmt.Sprint(status, " ", body)
					}
				}
			}
		}(i)
	}
	ready.Wait()
	c0, a0, g0, _ := stats()
	start := time.Now()
	until = start.Add(d)
	close(startGate)
	wg.Wait()
	elapsed := time.Since(start).Seconds()
	c1, a1, g1, heap := stats()
	var all []int64
	bad := 0
	for _, b := range workers {
		all = append(all, b.times...)
		if b.failures > 0 && bad == 0 {
			fmt.Println("failure", mode, b.reason)
		}
		bad += b.failures
	}
	sort.Slice(all, func(i, j int) bool { return all[i] < all[j] })
	pct := func(q float64) float64 { return float64(all[int(math.Ceil(q*float64(len(all))))-1]) / 1e6 }
	fmt.Fprintf(w, "%s,%d,%d,%d,%d,%.5f,%.2f,%.4f,%.4f,%.4f,%.4f,%.3f,%.1f,%d,%.2f\n", mode, round, n, len(all), bad, elapsed, float64(len(all)-bad)/elapsed, pct(.5), pct(.95), pct(.99), pct(1), float64(c1-c0)/1e9/elapsed, float64(a1-a0)/float64(len(all)), g1-g0, float64(heap)/1048576)
	if bad > 0 {
		panic("unexpected response, inspect raw row")
	}
}
func main() {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		io.WriteString(w, `"ok-`+r.URL.Query().Get("spuId")+`"`)
	}))
	defer upstream.Close()
	backend = upstream.URL
	cmd := exec.Command(".work/server", "-test.run=^TestRunLocalBenchmark$", "-test.timeout=9m", "-test.cpuprofile="+dir+"/cpu.out", "-test.memprofile="+dir+"/heap.out")
	cmd.Env = append(os.Environ(), "BENCH_UPSTREAM="+backend)
	cmd.Stdout = os.Stdout
	cmd.Stderr = os.Stderr
	must(cmd.Start())
	defer func() {
		must(os.WriteFile(dir+"/stopgo", nil, 0600))
		must(cmd.Wait())
	}()
	for i := 0; i < 150; i++ {
		b, _ := os.ReadFile(dir + "/addr")
		if a := strings.Fields(string(b)); len(a) == 2 {
			serverURL = a[0]
			statsURL = a[1]
			break
		}
		time.Sleep(100 * time.Millisecond)
	}
	if serverURL == "" {
		panic("gateway startup failed")
	}
	modes := []string{"direct", "proxy", "auth", "limit", "echo", "snapshot"}
	for _, m := range modes {
		if status, b := query(m, 42); status != 200 {
			panic(fmt.Sprint(m, status, b))
		}
	}
	for i := 0; i < 11; i++ {
		s, b := query("throttle", 0)
		if (i < 10 && s != 200) || (i == 10 && s != 429) {
			panic(fmt.Sprint("throttle", s, b))
		}
	}
	f, e := os.Create(filepath.Join(output, "gateway.csv"))
	must(e)
	defer f.Close()
	fmt.Fprintln(f, "mode,round,workers,requests,errors,seconds,ok_per_s,p50_ms,p95_ms,p99_ms,max_ms,go_cores,bytes_per_request,gc,heap_end_mb")
	if os.Getenv("EXTRA") == "1" {
		for _, m := range []string{"proxy", "pooled", "snapshot"} {
			sample(io.Discard, m, 0, 16, time.Second)
		}
		for r := 1; r <= 4; r++ {
			for j := 0; j < 2; j++ {
				sample(f, []string{"proxy", "pooled"}[(j+r-1)%2], r, 32, 5*time.Second)
			}
		}
		for r := 1; r <= 6; r++ {
			sample(f, "snapshot", r, 48, 10*time.Second)
		}
		return
	}
	rounds, period, levels := 3, 4*time.Second, []int{8, 48}
	if os.Getenv("QUICK") == "1" {
		rounds, period, levels = 1, 300*time.Millisecond, []int{8}
	}
	for _, m := range modes {
		sample(io.Discard, m, 0, 16, min(time.Second, period))
	}
	for r := 1; r <= rounds; r++ {
		for _, n := range levels {
			for j := range modes {
				sample(f, modes[(j+2*(r-1))%len(modes)], r, n, period)
			}
		}
	}
}
