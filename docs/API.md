# API Reference Documentation

This document provides comprehensive documentation for all available endpoints in the SentinelFlow API.

## Table of Contents

- [Authentication](#authentication)
- [Rate Limiting Operations](#rate-limiting-operations)
- [Configuration Management](#configuration-management)
- [Administrative Operations](#administrative-operations)
- [API Keys, Access Log and Changes](#api-keys-access-log-and-changes)
- [Alerts](#alerts)
- [Analytics](#analytics)
- [Load Tests](#load-tests)
- [Performance Monitoring](#performance-monitoring)
- [Benchmarking](#benchmarking)
- [Metrics and Health](#metrics-and-health)
- [Error Handling](#error-handling)
- [Request/Response Examples](#request-response-examples)

## Authentication

### API Key Authentication

Rate limit checks need an API key, in the request body or, for [gateways](#check-for-a-gateway), in the header `X-Api-Key`. The server accepts the keys in `API_KEYS` (comma-separated) and those created under [`/admin/api-keys`](#api-keys-access-log-and-changes):

```json
{
  "key": "user:123",
  "tokens": 1,
  "apiKey": "your-api-key-here"
}
```

### Admin Authentication

Every endpoint except `/api/ratelimit/check`, `/api/ratelimit/gateway`, `/actuator/health`, `/actuator/prometheus` and the API documentation needs an admin token. Reading needs the role `VIEWER`, changing needs `OPERATOR`. Log in with `ADMIN_USERNAME` (default `admin`) and `ADMIN_PASSWORD`:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/admin/auth/token \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"your-admin-password"}' | jq -r .token)
```

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/admin/keys
```

A token is valid for one hour. After 10 logins per minute from one address, further attempts get `429`.

## Rate Limiting Operations

### Check Rate Limit

**Endpoint**: `POST /api/ratelimit/check`

**Description**: Check if a request is allowed for the given key based on configured rate limits.

**Request Body**:
```json
{
  "key": "user:123",
  "tokens": 1,
  "apiKey": "your-api-key"
}
```

**Response**:
```json
{
  "key": "user:123",
  "tokensRequested": 1,
  "allowed": true,
  "limit": 10,
  "remaining": 9,
  "resetAfterMs": 500
}
```

| Field | Header | Meaning |
|---|---|---|
| `limit` | `X-RateLimit-Limit` | The size of the limit |
| `remaining` | `X-RateLimit-Remaining` | How much is left |
| `resetAfterMs` | `X-RateLimit-Reset` (seconds) | Time until the whole limit is available again |
| `retryAfterMs` | `Retry-After` (seconds) | Only with `429`: when this request would be allowed, if nobody else asks. Missing if it never would be, because it asks for more tokens than the limit has |
| `wouldBlock` | | `true` if the limit is in [test mode](#test-mode) and would have refused the request |

With several limits these are the values of the one with the least left. The header times are rounded up.

**Status Codes**:
- `200 OK` - Request allowed
- `429 Too Many Requests` - Rate limit exceeded
- `401 Unauthorized` - Invalid API key
- `403 Forbidden` - IP address blocked, or the API key may not be used for this key

### Check for a Gateway

**Endpoint**: `/api/ratelimit/gateway`, any method

**Description**: The same check with headers instead of JSON, for NGINX and Envoy. Ready configurations are in [examples/gateways](../examples/gateways/README.md).

| Request header | Meaning |
|---|---|
| `X-RateLimit-Key` | The key. The gateway must set it itself and not pass on what a caller sent |
| `X-RateLimit-Tokens` | Default 1 |
| `X-Api-Key` | The API key |

The answer has no body, the same status codes and headers as above, and `X-RateLimit-Exceeded: true` or `false`. The parameter `limited` changes the status for a used-up limit: NGINX needs `?limited=403`, because it turns `429` into `500`.

### Test Mode

A limit with `"testMode": true` counts requests but refuses none, so you can try a new limit on real traffic. The answer has `"wouldBlock": true` for each request it would have refused. `GET /metrics` counts them in `totalWouldBlockRequests`, Prometheus in `sentinel_requests_would_block_total`, and the dashboard shows them per key.

```bash
curl -H "Authorization: Bearer $TOKEN" -X POST "http://localhost:8080/api/ratelimit/config/patterns/user:*" \
  -H "Content-Type: application/json" -d '{"capacity": 100, "refillRate": 10, "testMode": true}'
```

### Composite Rate Limiting (**NEW**)

**Endpoint**: `POST /api/ratelimit/check` (with composite configuration)

**Description**: Check rate limits using multiple algorithms with configurable combination logic for sophisticated rate limiting scenarios.

**Request Body**:
```json
{
  "key": "enterprise:customer:123",
  "tokens": 1,
  "algorithm": "COMPOSITE",
  "compositeConfig": {
    "limits": [
      {
        "name": "api_calls",
        "algorithm": "TOKEN_BUCKET",
        "capacity": 10000,
        "refillRate": 1000,
        "scope": "API",
        "weight": 1.0,
        "priority": 1
      },
      {
        "name": "bandwidth",
        "algorithm": "LEAKY_BUCKET",
        "capacity": 100,
        "refillRate": 50,
        "scope": "BANDWIDTH",
        "weight": 1.0,
        "priority": 2
      }
    ],
    "combinationLogic": "ALL_MUST_PASS",
    "weights": {
      "api_calls": 1.0,
      "bandwidth": 1.0
    },
    "hierarchical": false
  }
}
```

**Response (Allowed)**:
```json
{
  "key": "enterprise:customer:123",
  "tokensRequested": 1,
  "allowed": true,
  "componentResults": {
    "api_calls": {
      "allowed": true,
      "currentTokens": 9999,
      "capacity": 10000,
      "scope": "API"
    },
    "bandwidth": {
      "allowed": true,
      "currentTokens": 99,
      "capacity": 100,
      "scope": "BANDWIDTH"
    }
  },
  "limitingComponent": null,
  "combinationResult": {
    "logic": "ALL_MUST_PASS",
    "overallScore": 1.0,
    "componentScores": {
      "api_calls": 1.0,
      "bandwidth": 1.0
    }
  }
}
```

**Response (Rate Limited)**:
```json
{
  "key": "enterprise:customer:123",
  "tokensRequested": 1,
  "allowed": false,
  "componentResults": {
    "api_calls": {
      "allowed": false,
      "currentTokens": 0,
      "capacity": 10000,
      "scope": "API"
    },
    "bandwidth": {
      "allowed": true,
      "currentTokens": 50,
      "capacity": 100,
      "scope": "BANDWIDTH"
    }
  },
  "limitingComponent": "api_calls",
  "combinationResult": {
    "logic": "ALL_MUST_PASS",
    "overallScore": 0.0,
    "componentScores": {
      "api_calls": 0.0,
      "bandwidth": 1.0
    }
  }
}
```

All limits are checked in one step: a request that one of them refuses uses up none of the others.

A limit with a `key` is shared by all requests that name it, for example one for a whole company next to the user's own: `{"name": "company", "key": "org:acme", "algorithm": "TOKEN_BUCKET", "capacity": 5000, "refillRate": 500}`. The API key must be allowed to use that key too.

**Combination Logic Types**:
- `ALL_MUST_PASS`: AND operation - all components must allow the request
- `ANY_CAN_PASS`: OR operation - at least one component allows the request
- `WEIGHTED_AVERAGE`: Score-based evaluation using component weights (>50% threshold)
- `HIERARCHICAL_AND`: Scope-ordered evaluation (USER → TENANT → GLOBAL)
- `PRIORITY_BASED`: High-priority components checked first with fail-fast logic

**Use Cases**:
- **SaaS Platforms**: API calls + bandwidth + compliance limits
- **Financial Systems**: Transaction rate + volume + velocity checks
- **Gaming Platforms**: Actions per second + chat messages + resource usage
- **IoT Platforms**: Device commands + data transfer + connection limits

## Configuration Management

### Get Current Configuration

**Endpoint**: `GET /api/ratelimit/config`

**Description**: Retrieve current rate limiter configuration including default settings, per-key configurations, and patterns.

**Response**:
```json
{
  "capacity": 10,
  "refillRate": 2,
  "cleanupIntervalMs": 60000,
  "algorithm": "TOKEN_BUCKET",
  "keys": {
    "premium_user": {
      "capacity": 100,
      "refillRate": 20,
      "algorithm": "TOKEN_BUCKET"
    }
  },
  "patterns": {
    "api:*": {
      "capacity": 50,
      "refillRate": 10,
      "algorithm": "SLIDING_WINDOW"
    },
    "batch:*": {
      "capacity": 1000,
      "refillRate": 100,
      "algorithm": "FIXED_WINDOW"
    }
  }
}
```

### Update Default Configuration

**Endpoint**: `POST /api/ratelimit/config/default`

**Description**: Update default rate limiting configuration that applies to all keys without specific overrides.

**Request Body**:
```json
{
  "capacity": 20,
  "refillRate": 5,
  "cleanupIntervalMs": 30000,
  "algorithm": "TOKEN_BUCKET"
}
```

### Set Per-Key Configuration

**Endpoint**: `POST /api/ratelimit/config/keys/{key}`

**Description**: Set specific rate limiting configuration for a particular key.

**Path Parameters**:
- `key` - The rate limiting key (e.g., "premium_user", "user:123")

**Request Body**:
```json
{
  "capacity": 100,
  "refillRate": 25,
  "cleanupIntervalMs": 30000,
  "algorithm": "SLIDING_WINDOW"
}
```

### Set Pattern Configuration

**Endpoint**: `POST /api/ratelimit/config/patterns/{pattern}`

**Description**: Set rate limiting configuration for keys matching a pattern.

**Path Parameters**:
- `pattern` - The key pattern (e.g., "api:*", "user:*")

**Request Body**:
```json
{
  "capacity": 50,
  "refillRate": 15
}
```

### Remove Key Configuration

**Endpoint**: `DELETE /api/ratelimit/config/keys/{key}`

**Description**: Remove specific configuration for a key, reverting to pattern or default configuration.

### Remove Pattern Configuration

**Endpoint**: `DELETE /api/ratelimit/config/patterns/{pattern}`

**Description**: Remove pattern-based configuration.

### Reload Configuration

**Endpoint**: `POST /api/ratelimit/config/reload`

**Description**: Clear configuration caches and reload settings from current configuration.

### Get Configuration Statistics

**Endpoint**: `GET /api/ratelimit/config/stats`

**Description**: Get statistics about current configuration state.

**Response**:
```json
{
  "cacheSize": 25,
  "bucketCount": 15,
  "keyConfigCount": 3,
  "patternConfigCount": 2
}
```

## Administrative Operations

> **Note**: All admin endpoints need an admin token, see [Admin Authentication](#admin-authentication).

### List Active Keys

**Endpoint**: `GET /admin/keys`

**Description**: List all currently active rate limiting keys with their statistics.

**Authentication**: Required

**Response**:
```json
{
  "keys": [
    {
      "key": "user:123",
      "capacity": 10,
      "refillRate": 2,
      "cleanupIntervalMs": 60000,
      "algorithm": "TOKEN_BUCKET",
      "lastAccessTime": 1673123456789,
      "active": true
    }
  ],
  "totalKeys": 1,
  "activeKeys": 1
}
```

### Reset a Counter

**Endpoint**: `POST /admin/keys/reset?key={key}`

**Description**: Give a key its full limit back at once. Its configuration stays.

**Authentication**: Required, as operator

**Response**: `204`

### Blocked Keys

| Endpoint | Answer |
|---|---|
| `GET /admin/abuse/blocked` | `blockedKeys` with `key`, `reason`, `blockedAt` and `expiresAt`, their `total`, and `enabled`: whether abuse blocking is on |
| `POST /admin/abuse/unblock?key={key}` | `204` |

### Get Key Limits

**Endpoint**: `GET /admin/limits/{key}`

**Description**: Get current rate limiting configuration for a specific key.

**Authentication**: Required

**Path Parameters**:
- `key` - The rate limiting key

**Response**:
```json
{
  "key": "user:123",
  "capacity": 10,
  "refillRate": 2,
  "cleanupIntervalMs": 60000,
  "algorithm": "TOKEN_BUCKET"
}
```

### Update Key Limits

**Endpoint**: `PUT /admin/limits/{key}`

**Description**: Update rate limiting configuration for a specific key with immediate effect.

**Authentication**: Required

**Path Parameters**:
- `key` - The rate limiting key

**Request Body**:
```json
{
  "capacity": 50,
  "refillRate": 10,
  "cleanupIntervalMs": 30000,
  "algorithm": "TOKEN_BUCKET"
}
```

**Available Algorithms**:
- `TOKEN_BUCKET` - Allows bursts, gradual refill (default)
- `SLIDING_WINDOW` - Precise rate control within rolling window
- `FIXED_WINDOW` - Memory-efficient with predictable resets

### Remove Key Limits

**Endpoint**: `DELETE /admin/limits/{key}`

**Description**: Remove custom configuration for a key and clear its active bucket.

**Authentication**: Required

**Path Parameters**:
- `key` - The rate limiting key

## API Keys, Access Log and Changes

API keys are stored as SHA-256 fingerprints, so a secret is only in the response that creates it. Changes reach every instance within 5 seconds.

| Endpoint | Body or parameters | Answer |
|---|---|---|
| `GET /admin/api-keys` | | All keys with usage of the last 30 days. `managed` is `false` for keys from `API_KEYS`, which cannot be changed here. |
| `POST /admin/api-keys` | `{"name": "Shop backend", "expiresAt": "2027-06-30T00:00:00Z", "patterns": ["shop:*"]}`, `expiresAt` and `patterns` are optional | `201` with `id`, `name` and `secret` |
| `POST /admin/api-keys/{id}/regenerate` | | `id`, `name` and the new `secret` |
| `PATCH /admin/api-keys/{id}` | `{"enabled": false}` or `{"patterns": ["shop:*"]}` | `204` |
| `DELETE /admin/api-keys/{id}` | | `204` |
| `GET /admin/api-keys/{id}/usage` | | Requests of the last 7 days |
| `GET /admin/access-log` | `apiKeyId`, `key`, `status` (200, 401, 403, 429), `limit` (up to 1000), all optional | The latest checks, newest first |
| `GET /admin/changes` | `user`, `path`, `limit`, all optional | Who changed what and when, newest first |

With `patterns`, an API key only works for rate limit keys that match one of them; anything else gets `403`. Without patterns it works for every key.

Every change that an admin makes is recorded with time, user, address, path and what was sent, without passwords and secrets. The latest 2,000 are kept, and each is also written to the log by `io.sentinelflow.changes`.

## Alerts

What is sent and when is described in [CONFIGURATION.md](../CONFIGURATION.md#alerts).

| Endpoint | Body | Answer |
|---|---|---|
| `GET /api/alerts` | | `id`, `name`, `host` and `rejections` of each. The whole address is never returned |
| `POST /api/alerts` | `{"name": "Team channel", "url": "https://hooks.slack.com/services/...", "rejections": 100}` | `201`, or `400` when alerts may not be sent there |
| `POST /api/alerts/{id}/test` | | `204`, or `502` with the reason when it did not arrive |
| `DELETE /api/alerts/{id}` | | `204` |

## Analytics

Counts the checks of callers; load tests are left out. History is kept for 70 days, in Redis or, without Redis, in memory.

| Endpoint | Body or parameters | Answer |
|---|---|---|
| `GET /api/analytics/report` | `from`, `to`, such as `2026-12-01T00:00:00Z` | Totals, the period before, points over time, algorithms, busiest keys |
| `GET /api/analytics/schedules` | | The report schedules |
| `POST /api/analytics/schedules` | `{"name": "Weekly traffic", "frequency": "WEEKLY", "hour": 8, "timeZone": "Europe/Berlin"}`, or `DAILY`, `MONTHLY` | `201` with the schedule |
| `POST /api/analytics/schedules/{id}/run` | | `201` with a report about the last full day, week or month |
| `DELETE /api/analytics/schedules/{id}` | | `204`, its reports stay |
| `GET /api/analytics/reports` | | The last 100 reports |
| `DELETE /api/analytics/reports/{id}` | | `204` |

## Load Tests

The server sends itself real HTTP requests. One test runs at a time.

```bash
curl -X POST http://localhost:8080/api/load-tests -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"keyPrefix":"load-test","rate":100,"seconds":30,"clients":10,"tokens":1,"pattern":"RAMP","timeoutMs":2000}'
```

`pattern` is `STEADY`, `RAMP`, `STEPS`, `SPIKE` or `BURST`. Optional: `algorithm` to use instead of the configured one, and `headers` as an object.

| Endpoint | Answer |
|---|---|
| `POST /api/load-tests` | `202`, or `409` while another test is running |
| `GET /api/load-tests/current` | The running or latest test, updated every second, `204` when there was none |
| `POST /api/load-tests/{id}/stop` | `202` |
| `GET /api/load-tests/results` | The last 30 tests |
| `GET /api/load-tests/setups` | The saved setups |
| `POST /api/load-tests/setups` | `204`. Body: `{"name": "...", "settings": {...}}`, replaces a setup with the same name |
| `DELETE /api/load-tests/setups?name=...` | `204` |

## Performance Monitoring

### Store Performance Baseline

**Endpoint**: `POST /api/performance/baseline`

**Description**: Store a new performance baseline for future regression analysis.

**Request Body**:
```json
{
  "testName": "rate-limiter-load-test",
  "timestamp": "2024-01-15T10:30:00Z",
  "averageResponseTime": 15.5,
  "throughputPerSecond": 1250.0,
  "successRate": 98.5,
  "maxResponseTime": 45.2,
  "p95ResponseTime": 25.0,
  "errorRate": 1.5
}
```

### Analyze Performance Regression

**Endpoint**: `POST /api/performance/regression/analyze`

**Description**: Compare current performance against historical baselines to detect regressions.

**Query Parameters**:
- `responseTimeThreshold` (optional) - Custom response time regression threshold (percentage)
- `throughputThreshold` (optional) - Custom throughput regression threshold (percentage)
- `successRateThreshold` (optional) - Custom success rate regression threshold (percentage)

**Request Body**: Same as baseline format

**Response**:
```json
{
  "testName": "rate-limiter-load-test",
  "regressionDetected": true,
  "severity": "HIGH",
  "responseTimeRegression": {
    "current": 18.7,
    "baseline": 15.5,
    "change": 20.6,
    "threshold": 20.0,
    "isRegression": true
  },
  "throughputRegression": {
    "current": 1180.0,
    "baseline": 1250.0,
    "change": -5.6,
    "threshold": 15.0,
    "isRegression": false
  },
  "summary": "Performance regression detected in response time"
}
```

### Store and Analyze

**Endpoint**: `POST /api/performance/baseline/store-and-analyze`

**Description**: Perform regression analysis and then store the baseline for future comparisons.

### Get Performance Baselines

**Endpoint**: `GET /api/performance/baseline/{testName}`

**Description**: Retrieve historical performance baselines for a test.

**Path Parameters**:
- `testName` - Name of the test

**Query Parameters**:
- `limit` (optional, default: 10) - Maximum number of baselines to return

### Get Performance Trend

**Endpoint**: `GET /api/performance/trend/{testName}`

**Description**: Get performance trend data over time.

**Path Parameters**:
- `testName` - Name of the test

**Query Parameters**:
- `limit` (optional, default: 20) - Maximum number of data points

### Performance Health Check

**Endpoint**: `GET /api/performance/health`

**Description**: Check if performance monitoring service is operational.

## Benchmarking

### Run Benchmark

**Endpoint**: `POST /api/benchmark/run`

**Description**: Execute a performance benchmark with configurable parameters.

**Request Body**:
```json
{
  "concurrentThreads": 10,
  "requestsPerThread": 100,
  "durationSeconds": 30,
  "keyPrefix": "benchmark",
  "tokensPerRequest": 1,
  "delayBetweenRequestsMs": 0
}
```

**Response**:
```json
{
  "totalRequests": 1000,
  "successCount": 850,
  "errorCount": 0,
  "durationSeconds": 30.2,
  "throughputPerSecond": 28.15,
  "successRate": 85.0,
  "concurrentThreads": 10,
  "requestsPerThread": 100
}
```

### Benchmark Health Check

**Endpoint**: `GET /api/benchmark/health`

**Description**: Check if benchmark service is operational.

## Metrics and Health

### Get System Metrics

**Endpoint**: `GET /metrics`

**Description**: Retrieve comprehensive system metrics.

**Response**:
```json
{
  "keyMetrics": {
    "user:123": {
      "requestCount": 150,
      "allowedCount": 145,
      "deniedCount": 5,
      "lastAccess": "2024-01-15T10:30:00Z"
    }
  },
  "redisConnected": true,
  "totalAllowedRequests": 1450,
  "totalDeniedRequests": 50
}
```

### Application Health

**Endpoint**: `GET /actuator/health`

**Description**: Spring Boot application health status.

### Prometheus Metrics

**Endpoint**: `GET /actuator/prometheus`

**Description**: Prometheus-compatible metrics for monitoring integration.

## Error Handling

### Standard Error Response

```json
{
  "error": "Invalid request"
}
```

### Common Status Codes

| Code | Description | Common Scenarios |
|------|-------------|------------------|
| 200  | OK | Successful operation |
| 400  | Bad Request | Invalid request data, missing required fields |
| 401  | Unauthorized | Invalid or missing API key |
| 403  | Forbidden | IP address blocked, admin access denied |
| 404  | Not Found | Resource not found |
| 429  | Too Many Requests | Rate limit exceeded |
| 500  | Internal Server Error | System error, database connectivity issues |

### Rate Limiting Error Details

When rate limit is exceeded (HTTP 429), the body is the same as for an allowed request, with `allowed` set to `false`:

```json
{
  "key": "user:123",
  "tokensRequested": 5,
  "allowed": false
}
```

## Request/Response Examples

### Complete Rate Limiting Flow

1. **Check if request is allowed**:
   ```bash
   curl -X POST http://localhost:8080/api/ratelimit/check \
     -H "Content-Type: application/json" \
     -d '{"key":"user:123", "apiKey": "your-api-key","tokens":1}'
   ```

2. **If rate limited, wait and configure higher limits**:
   ```bash
   # Set higher limits for this user
   curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/user:123 \
     -H "Content-Type: application/json" \
     -d '{"capacity":50,"refillRate":10}'
   ```

3. **Monitor performance**:
   ```bash
   curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/metrics
   ```

### Batch Configuration Update

```bash
# Update default limits
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/default \
  -H "Content-Type: application/json" \
  -d '{"capacity":20,"refillRate":5}'

# Set API endpoint pattern limits
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/patterns/api:v1:* \
  -H "Content-Type: application/json" \
  -d '{"capacity":100,"refillRate":20}'

# Reload to apply changes
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/reload
```

### Performance Monitoring Workflow

```bash
# Store baseline after load test
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/performance/baseline \
  -H "Content-Type: application/json" \
  -d '{
    "testName": "daily-load-test",
    "timestamp": "'$(date -u +%Y-%m-%dT%H:%M:%SZ)'",
    "averageResponseTime": 15.2,
    "throughputPerSecond": 1200.0,
    "successRate": 99.1
  }'

# Later, analyze new results for regression
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/performance/regression/analyze \
  -H "Content-Type: application/json" \
  -d '{
    "testName": "daily-load-test",
    "timestamp": "'$(date -u +%Y-%m-%dT%H:%M:%SZ)'",
    "averageResponseTime": 18.7,
    "throughputPerSecond": 1100.0,
    "successRate": 97.8
  }'
```

## API Integration Patterns

### Circuit Breaker Pattern

```bash
# Check service health before making requests
health=$(curl -s -o /dev/null -w "%{http_code}" http://localhost:8080/actuator/health)

if [ "$health" = "200" ]; then
  # Service is healthy, proceed with rate limit check
  curl -X POST http://localhost:8080/api/ratelimit/check \
    -H "Content-Type: application/json" \
    -d '{"key":"user:123", "apiKey": "your-api-key","tokens":1}'
else
  echo "Service unavailable, circuit breaker open"
fi
```

### Graceful Degradation

```bash
# Try rate limit check with fallback
response=$(curl -s -w "%{http_code}" -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key":"user:123", "apiKey": "your-api-key","tokens":1}')

http_code="${response: -3}"
body="${response%???}"

case $http_code in
  200)
    echo "Request allowed"
    ;;
  429)
    echo "Rate limited - applying backoff"
    sleep 1
    ;;
  *)
    echo "Service error - allowing request (fail open)"
    ;;
esac
```

This API reference provides comprehensive documentation for integrating with the SentinelFlow service. For interactive exploration of the API, visit the Swagger UI at `/swagger-ui/index.html` when the service is running.