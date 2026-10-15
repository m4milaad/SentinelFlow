# Recipes

Each one solves a whole problem. `$TOKEN` is an [admin token](../guides/api.md#signing-in), everything else can be copied. Most of it can also be clicked in the dashboard.

For calls from your code, there are [libraries for Spring Boot, Node.js and Python](../../clients/README.md), and [a short client for Go](go.md) to copy.

## Stop password guessing

Five attempts per account and minute, counted before you look at the password:

```bash
curl -X POST "http://localhost:8080/api/ratelimit/config/patterns/login:*" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"capacity": 5, "refillRate": 1, "algorithm": "FIXED_WINDOW"}'
```

```python
if not limiter.check(f"login:{email}").allowed:
    return "Too many attempts, try again in a minute", 429
```

Create the Python client with `on_failure="block"` here: during an outage, no sign-in is better than unlimited guessing. Then let the server tell your team when an account is under attack:

```bash
curl -X POST http://localhost:8080/api/alerts \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"name": "Security channel", "url": "https://hooks.slack.com/services/...", "rejections": 50}'
```

## One API key per team, each only for its own limits

Without restrictions, a leaked API key could use up the limits of everybody. Give the shop a key that only works for `shop:` keys:

```bash
curl -X POST http://localhost:8080/admin/api-keys \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"name": "Shop backend", "patterns": ["shop:*"], "expiresAt": "2027-12-31T00:00:00Z"}'
```

The secret is only in this answer. A check for `billing:7` with this API key gets `403`. The dashboard shows how much each API key is used and warns a week before it expires.

## Free and paid plans

```bash
for plan in "free 20 1" "pro 500 50"; do
  set -- $plan
  curl -X POST "http://localhost:8080/api/ratelimit/config/patterns/plan:$1:*" \
    -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d "{\"capacity\": $2, \"refillRate\": $3}"
done
```

Your service builds the key from the plan: `plan:pro:acme`. One customer who needs more gets a limit for exactly this key, and the pattern stays for the others:

```bash
curl -X POST "http://localhost:8080/api/ratelimit/config/keys/plan:pro:acme" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"capacity": 2000, "refillRate": 200}'
```

### A monthly allowance

20 requests per second, and 10,000 in any 30 days. Both are decided in one step, so a request that is too fast does not use up the allowance:

```bash
curl -X POST http://localhost:8080/api/ratelimit/check -H "Content-Type: application/json" -d '{
  "key": "plan:free:acme", "apiKey": "your-api-key",
  "compositeConfig": {"limits": [
    {"name": "speed",     "algorithm": "SLIDING_WINDOW", "capacity": 20},
    {"name": "allowance", "algorithm": "SLIDING_WINDOW", "capacity": 10000, "windowSeconds": 2592000}
  ]}
}'
```

`limitingComponent` in a `429` says which of them refused, so you can offer a bigger plan.

When employees have limits of their own as well, let them [share one](../guides/choosing-a-limit.md#several-limits-for-one-request).

## Lower a limit without surprises

1. Set the new limit with `"testMode": true`. It refuses nobody.
2. Wait a day or two, then look who would have been refused, in the dashboard or with `GET /metrics`:

   ```bash
   curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/metrics \
     | jq '.keyMetrics | map_values(.wouldBlockRequests) | with_entries(select(.value > 0))'
   ```

3. Talk to them, or choose another number.
4. Send the limit again without `testMode`. `GET /admin/changes` shows who changed it and when.

## Protect old services that nobody wants to touch

Let the gateway ask. The [NGINX and Envoy files](../../deploy/gateways/README.md) need an address and an API key, the services stay as they are.

## Slow down when a service is struggling

With [adaptive limits](../guides/adaptive-rate-limiting.md) on, a service reports how it is doing, and its limits go down until it has recovered:

```js
setInterval(() => limiter.reportHealth({
  keys: "shop:*", instance: process.env.HOSTNAME, cpuUtilization: os.loadavg()[0] / os.cpus().length,
}), 15_000);
```

## Notice a slower release in your pipeline

Run the same load test before each release and let the server compare:

```bash
curl -s -X POST http://localhost:8080/api/performance/baseline/store-and-analyze \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"testName": "checkout", "averageResponseTime": 42, "maxResponseTime": 310,
       "throughputPerSecond": 900, "successRate": 99.9, "commitHash": "'"$GIT_COMMIT"'"}' \
  | jq -e '.hasRegression | not'
```

The last line fails the step when a value got clearly worse. See [load testing](../guides/load-testing.md#comparing-releases).
