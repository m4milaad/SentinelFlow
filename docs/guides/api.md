# API

Everything the server answers, by topic. The same with all fields, and a form to try it, is at `/swagger-ui/index.html` of a running server, and as JSON at `/v3/api-docs`. Both are off in the `production` profile.

- [Signing in](#signing-in)
- [Checks](#checks): the part that your services use
- [Limits](#limits), [schedules, country rules and adaptive limits](#schedules-country-rules-and-adaptive-limits)
- [Keys and counters](#keys-and-counters), [API keys](#api-keys), [records](#records)
- [Alerts](#alerts), [blocked callers](#blocked-callers), [analytics](#analytics)
- [Load tests](#load-tests), [results of load tests](#results-of-load-tests)
- [Health and metrics](#health-and-metrics)
- [When something is refused](#when-something-is-refused)

## Signing in

Services and people prove who they are in different ways:

| Who | How | For |
|---|---|---|
| A service | An API key, as `apiKey` in the body or in the header `X-Api-Key` | Checks and health reports |
| A person, or a script that changes settings | A token from `/admin/auth/token`, as `Authorization: Bearer ...` | Everything else |

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/admin/auth/token \
  -H "Content-Type: application/json" \
  -d '{"username": "admin", "password": "your-admin-password"}' | jq -r .token)
```

A token lasts one hour. The role of the account decides what it is good for: `VIEWER` reads, `OPERATOR` also changes, `SUPER_ADMIN` also sees the other `/actuator` pages. `GET /admin/auth/whoami` says who a token belongs to. One address can try to sign in 10 times per minute.

Public are only health, `/actuator/info`, `/actuator/prometheus`, the API documentation and the files of the dashboard.

## Checks

### `POST /api/ratelimit/check`

```bash
curl -i -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key": "user:42", "tokens": 3, "apiKey": "your-api-key"}'
```

```
HTTP/1.1 200
X-RateLimit-Limit: 10
X-RateLimit-Remaining: 7
X-RateLimit-Reset: 2

{"key":"user:42","tokensRequested":3,"allowed":true,"limit":10,"remaining":7,"resetAfterMs":1500}
```

`200` means go ahead, `429` means no. What you can send:

| Field | |
|---|---|
| `key` | What is limited. Required |
| `tokens` | How much this request costs. 1 if missing |
| `apiKey` | Required |
| `algorithm`, `compositeConfig` | [Several limits for one request](choosing-a-limit.md#several-limits-for-one-request) |
| `clientInfo` | Where the caller is, for [country rules](geographic-rate-limiting.md) |

What you get:

| Field | Header | |
|---|---|---|
| `allowed` | | The answer |
| `limit` | `X-RateLimit-Limit` | The size of the limit |
| `remaining` | `X-RateLimit-Remaining` | What is left |
| `resetAfterMs` | `X-RateLimit-Reset`, in seconds | When the whole limit is available again |
| `retryAfterMs` | `Retry-After`, in seconds | Only with `429`: when this request would pass if nobody else asks. Missing if it never would, because it costs more than the limit has |
| `wouldBlock` | | `true` if the limit is in [test mode](choosing-a-limit.md#try-it-on-real-traffic-first) and would have refused |
| `geoInfo`, `appliedLimits` | | The country, and the [country rule](geographic-rate-limiting.md) that applied |
| `adaptiveInfo` | | The old and new limit while [adaptive limits](adaptive-rate-limiting.md) change it |

With several limits, the numbers are those of the one with the least left. Seconds are rounded up.

### Check for a gateway

`/api/ratelimit/gateway` is the same check with headers only, for any method. [NGINX and Envoy](../../deploy/gateways/README.md) use it.

| Request header | |
|---|---|
| `X-RateLimit-Key` | The key. The gateway must set it itself and must not pass on what a caller sent |
| `X-RateLimit-Tokens` | 1 if missing |
| `X-Api-Key` | The API key |

The answer has no body, the status and headers from above, and `X-RateLimit-Exceeded: true` or `false`. `?limited=403` changes the status of a refusal. NGINX needs that, because it turns `429` into `500`.

## Limits

| Call | |
|---|---|
| `GET /api/ratelimit/config` | The default and all limits for keys and patterns |
| `POST /api/ratelimit/config/default` | Change the default. Fields that are missing stay as they are |
| `POST /api/ratelimit/config/keys/{key}` | Set the limit of one key |
| `POST /api/ratelimit/config/patterns/{pattern}` | Set the limit of all keys that fit, such as `user:*` |
| `DELETE /api/ratelimit/config/keys/{key}` | Remove it |
| `DELETE /api/ratelimit/config/patterns/{pattern}` | Remove it |
| `POST /api/ratelimit/config/reload` | Start **all** counters again |
| `GET /api/ratelimit/config/stats` | How many limits and counters there are |

```json
{"capacity": 100, "refillRate": 10, "algorithm": "TOKEN_BUCKET", "testMode": false}
```

[Choosing a limit](choosing-a-limit.md) explains the fields, and [`windowSeconds`](choosing-a-limit.md#how-long-a-window-is) for the algorithms with windows. `cleanupIntervalMs` is how long a counter that is full again stays in the memory of an instance, 60000 if missing. Changes are saved, apply to the next request, and reach the other instances within 5 seconds. What was already used stays used.

`GET`, `PUT` and `DELETE /admin/limits/{key}` do the same for one key. They answer with the limit as JSON, and a change also starts the counter of the key again.

## Schedules, country rules and adaptive limits

They have their own pages, with their part of the API at the end:

| Paths | Page |
|---|---|
| `/api/ratelimit/schedule` | [Limits at certain times](schedules.md) |
| `/api/ratelimit/geographic` | [Limits by country](geographic-rate-limiting.md) |
| `/api/ratelimit/adaptive` | [Adaptive limits](adaptive-rate-limiting.md) |

## Keys and counters

| Call | |
|---|---|
| `GET /admin/keys` | The keys used lately on this instance, with the limit that applies to them |
| `POST /admin/keys/reset?key=user:42` | Give a key its whole limit back. The limit itself stays |

## API keys

Only fingerprints are saved, so a secret is in the answer that creates it and nowhere else. Changes reach every instance within 5 seconds.

| Call | |
|---|---|
| `GET /admin/api-keys` | All API keys with their use in the last 30 days. Those from the setting `API_KEYS` have `"managed": false` and can only be changed there |
| `POST /admin/api-keys` | Create one, see below. The answer has the `secret` |
| `PATCH /admin/api-keys/{id}` | `{"enabled": false}` turns it off, `{"patterns": ["shop:*"]}` changes what it is for |
| `POST /admin/api-keys/{id}/regenerate` | A new secret. The old one stops working |
| `DELETE /admin/api-keys/{id}` | Delete it |
| `GET /admin/api-keys/{id}/usage` | Requests of the last 7 days |

```json
{"name": "Shop backend", "patterns": ["shop:*"], "expiresAt": "2027-06-30T00:00:00Z"}
```

With `patterns`, it only works for rate limit keys that fit. Without `expiresAt`, it lasts until you delete it.

## Records

| Call | |
|---|---|
| `GET /admin/access-log` | The latest checks. Filters: `apiKeyId`, `key`, `status` (200, 401, 403 or 429), and `limit` up to 1000 |
| `GET /admin/changes` | Who changed what and when. Filters: `user`, `path`, `limit` |

Changes are recorded with what was sent, without passwords and secrets. How much is kept is in the [settings](configuration.md#what-is-kept).

## Alerts

[What is sent and when](configuration.md#alerts).

| Call | |
|---|---|
| `GET /api/alerts` | Where alerts go. Only the host is shown, because the whole address is a secret |
| `POST /api/alerts` | `{"name": "Team", "url": "https://hooks.slack.com/services/...", "rejections": 100}` |
| `POST /api/alerts/{id}/test` | Send a test message. `502` with the reason if it does not arrive |
| `DELETE /api/alerts/{id}` | Stop |

## Blocked callers

For [abuse blocking](configuration.md#abuse-blocking).

| Call | |
|---|---|
| `GET /admin/abuse/blocked` | Who is blocked, why and until when |
| `POST /admin/abuse/unblock?key=user:42` | Unblock a key. `POST /admin/abuse/unblock/{key}` does too, but not for keys with a slash |
| `GET /admin/abuse/audit` | What was done to whom, with `page` and `size` |

## Analytics

Counts what your services asked. Load tests are left out. The last 70 days are kept.

| Call | |
|---|---|
| `GET /api/analytics/report?from=...&to=...` | Totals, the period before, the course over time, algorithms and busiest keys. Times look like `2027-01-01T00:00:00Z` |
| `GET /api/analytics/schedules` | Reports that are made regularly |
| `POST /api/analytics/schedules` | `{"name": "Weekly", "frequency": "WEEKLY", "hour": 8, "timeZone": "Europe/Berlin"}`. Also `DAILY` and `MONTHLY` |
| `POST /api/analytics/schedules/{id}/run` | Make one now, about the last whole day, week or month |
| `DELETE /api/analytics/schedules/{id}` | Stop. Reports that exist stay |
| `GET /api/analytics/reports` | The last 100 reports |
| `DELETE /api/analytics/reports/{id}` | Delete one |

## Load tests

The server sends real HTTP requests to itself, one test at a time. [More about load testing](load-testing.md).

| Call | |
|---|---|
| `POST /api/load-tests` | Start one. `409` while another is running |
| `GET /api/load-tests/current` | The running or latest test, new every second |
| `POST /api/load-tests/{id}/stop` | Stop it |
| `GET /api/load-tests/results` | The last 30 |
| `GET /api/load-tests/setups` | Saved setups |
| `POST /api/load-tests/setups` | Save one: `{"name": "Evening", "settings": {...}}` |
| `DELETE /api/load-tests/setups?name=Evening` | Delete one |

```json
{"keyPrefix": "load-test", "rate": 100, "seconds": 30, "clients": 10, "tokens": 1, "pattern": "RAMP", "timeoutMs": 2000}
```

`pattern` is `STEADY`, `RAMP`, `STEPS`, `SPIKE` or `BURST`. `algorithm` and `headers` are optional.

`POST /api/benchmark/run` calls the limiter inside the server, without HTTP, and answers when it is done: `{"concurrentThreads": 10, "requestsPerThread": 1000, "durationSeconds": 30}`.

## Results of load tests

[Comparing releases](load-testing.md#comparing-releases) has an example.

| Call | |
|---|---|
| `POST /api/performance/baseline/store-and-analyze` | Compare a result with the one before, and store it |
| `POST /api/performance/baseline` | Only store it |
| `POST /api/performance/regression/analyze` | Only compare it. `responseTimeThreshold` (20), `throughputThreshold` (15) and `successRateThreshold` (5) are how many percent worse is fine |
| `GET /api/performance/baseline/{testName}` | The latest results, newest first, 10 unless you set `limit` |
| `GET /api/performance/trend/{testName}` | The same with 20 |

## Health and metrics

| Call | |
|---|---|
| `GET /actuator/health` | `UP` or `DOWN`. `/actuator/health/liveness` and `/readiness` are for Kubernetes |
| `GET /actuator/prometheus` | For Prometheus. Public, so do not route it to the internet |
| `GET /metrics` | Counts since the start, in total and for each key of the last hour, and whether Redis answers. Of the instance that you ask |

```json
{
  "keyMetrics": {"user:42": {"allowedRequests": 12, "deniedRequests": 3, "wouldBlockRequests": 0, "lastAccessTime": 1798884000000}},
  "redisConnected": true, "totalAllowedRequests": 12, "totalDeniedRequests": 3, "totalWouldBlockRequests": 0
}
```

`/api/performance/health` and `/api/benchmark/health` always answer with a fixed text.

Every answer has `X-Correlation-ID`, `X-Trace-ID` and `X-Span-ID`, and the log has the same ids. Send the first two along if you have your own, with letters, digits and `-`.

## When something is refused

The body is `{"error": "what is wrong"}`. A `429` of a check has the normal answer of a check instead.

| Status | |
|---|---|
| `400` | Something in the request is missing or wrong |
| `401` | No or a wrong API key, or no valid token |
| `403` | The API key is not for this rate limit key, the address may not call, or the role is not enough |
| `404` | It does not exist |
| `409` | A load test is running already |
| `429` | Over the limit, or too many attempts to sign in |
| `503` | Redis is away. Checks still work, changes do not |
