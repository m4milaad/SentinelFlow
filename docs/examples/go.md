# Go

There is no library for Go, but the API needs few lines. Copy this file. Like the [libraries](../../clients/README.md), it tells a refusal from an outage and never holds a request up for long.

```go
package ratelimit

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"time"
)

type Limiter struct {
	URL, APIKey    string
	BlockOnFailure bool // what happens to requests while SentinelFlow does not answer
}

type Result struct {
	Allowed      bool  `json:"allowed"`
	Remaining    int   `json:"remaining"`
	RetryAfterMs int64 `json:"retryAfterMs"`
}

var client = &http.Client{Timeout: 500 * time.Millisecond}

// Check asks for tokens. With an error, Result has the answer you chose for outages.
func (l Limiter) Check(ctx context.Context, key string, tokens int) (Result, error) {
	outage := Result{Allowed: !l.BlockOnFailure}
	body, err := json.Marshal(map[string]any{"key": key, "tokens": tokens, "apiKey": l.APIKey})
	if err != nil {
		return outage, err
	}
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, l.URL+"/api/ratelimit/check", bytes.NewReader(body))
	if err != nil {
		return outage, err
	}
	request.Header.Set("Content-Type", "application/json")
	response, err := client.Do(request)
	if err != nil {
		return outage, err
	}
	defer response.Body.Close()
	if response.StatusCode != http.StatusOK && response.StatusCode != http.StatusTooManyRequests {
		return outage, fmt.Errorf("sentinelflow answered %s", response.Status)
	}
	var result Result
	if err := json.NewDecoder(response.Body).Decode(&result); err != nil {
		return outage, err
	}
	return result, nil
}

// Limit answers 429 for callers who are over their limit.
func (l Limiter) Limit(next http.Handler, key func(*http.Request) string) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		result, _ := l.Check(r.Context(), key(r), 1) // log the error if you have a logger
		if !result.Allowed {
			w.Header().Set("Retry-After", fmt.Sprint((result.RetryAfterMs+999)/1000))
			http.Error(w, "Too many requests", http.StatusTooManyRequests)
			return
		}
		next.ServeHTTP(w, r)
	})
}
```

```go
limiter := ratelimit.Limiter{URL: "http://localhost:8080", APIKey: os.Getenv("SENTINELFLOW_API_KEY")}
http.ListenAndServe(":3000", limiter.Limit(mux, func(r *http.Request) string {
	return "user:" + r.Header.Get("X-User") // whatever your sign-in puts there
}))
```
