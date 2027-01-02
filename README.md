<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo-light.svg" alt="SentinelFlow" width="480">
</picture>

# SentinelFlow

**Distributed rate limiting for HTTP APIs**

[![Java](https://img.shields.io/badge/Java-25-orange.svg)](https://openjdk.java.net/projects/jdk/25/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2.1-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![Redis](https://img.shields.io/badge/Redis-8.x-red.svg)](https://redis.io/)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE.md)
[![CI/CD Pipeline](https://github.com/m4milaad/SentinelFlow/actions/workflows/ci-cd.yml/badge.svg?branch=main)](https://github.com/m4milaad/SentinelFlow/actions/workflows/ci-cd.yml)
[![Security: CodeQL and secret scan](https://github.com/m4milaad/SentinelFlow/actions/workflows/security.yml/badge.svg?branch=main)](https://github.com/m4milaad/SentinelFlow/actions/workflows/security.yml)
[![Backend coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fm4milaad%2FSentinelFlow%2Fbadges%2Fbackend-coverage.json)](CI-CD.md#what-blocks-a-merge)
[![Dashboard coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fm4milaad%2FSentinelFlow%2Fbadges%2Fdashboard-coverage.json)](CI-CD.md#what-blocks-a-merge)

[Quick start](#quick-start) · [Installation](#installation) · [Dashboard](#web-dashboard) · [API reference](#api-endpoints) · [Documentation](#documentation)

</div>

SentinelFlow decides whether to allow a request for a given key, such as `user:123`. Your application sends the key and token count to `POST /api/ratelimit/check`. The service returns `200` when the request is allowed and `429` when the limit is exhausted.

**Redis shares counters across instances.** Without Redis, each instance counts requests independently, so a limit no longer applies across the entire deployment.

## Features

- **Rate limits:** Choose from five [algorithms](#architecture) and configure limits for individual keys or wildcard patterns.
- **Adaptive rules:** Lower limits when traffic is unusual or your own services report that they are overloaded. Rules per country use the headers of your CDN.
- **Test mode:** Try a limit on real traffic. It counts what it would refuse and lets everything through.
- **Easy to connect:** [Clients](clients/README.md) for Spring Boot, Node.js and Python, and [ready configurations](examples/gateways/README.md) for NGINX and Envoy that need no change in your services.
- **Operations:** The built-in dashboard manages limits and API keys, shows who changed what, and runs load tests. Prometheus gets the metrics.
- **Deployment:** Run a standalone JAR, use Docker Compose, or deploy to Kubernetes.

## Quick Start

This example uses Bash, Java 25 or later, OpenSSL, and the [v2.1.0 JAR](#installation). Start Redis on `localhost:6379` for shared counters. Replace the example credentials before starting the service.

### 1. Start the Application

```bash
export API_KEYS=your-api-key               # comma-separated; clients send one of them as "apiKey"
export ADMIN_PASSWORD=your-admin-password  # login for the dashboard and the management API
export ADMIN_JWT_SIGNING_KEY=$(openssl rand -hex 32)

# Simple startup (Redis on localhost:6379; without Redis each instance counts in its own memory)
java -jar sentinelflow-2.1.0.jar

# With external Redis
java -jar sentinelflow-2.1.0.jar \
  --spring.data.redis.host=your-redis-server \
  --spring.data.redis.port=6379
```

### 2. Verify Health

```bash
curl http://localhost:8080/actuator/health
```

**Expected Response (default profile):**
```json
{
  "status": "UP"
}
```

When health details are enabled, the same endpoint can also include component-level entries such as `redis` and `rateLimiter`.

### 3. Test Rate Limiting

```bash
# Check rate limit for a key
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key": "user:123", "apiKey": "your-api-key", "tokens": 1}'
```

**Response:**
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

The status is `200` if the request is allowed and `429` if the limit is used up, then with `Retry-After`. The headers `X-RateLimit-Limit`, `-Remaining` and `-Reset` have the same numbers.

### Access Points

The application will be available at:
- **API**: http://localhost:8080
- **Web Dashboard**: http://localhost:8080, sign in with `admin` and your `ADMIN_PASSWORD`
- **Swagger UI**: http://localhost:8080/swagger-ui/index.html
- **Health Check**: http://localhost:8080/actuator/health
- **Metrics**: http://localhost:8080/actuator/prometheus

## Installation

### Option 1: Download JAR

Needs Java 25. The dashboard is inside.

```bash
wget https://github.com/m4milaad/SentinelFlow/releases/download/v2.1.0/sentinelflow-2.1.0.jar

# Verify the checksum (optional)
wget https://github.com/m4milaad/SentinelFlow/releases/download/v2.1.0/SHA256SUMS
sha256sum -c --ignore-missing SHA256SUMS
```

### Option 2: Docker

```bash
# Run the image directly
docker run -p 8080:8080 \
  -e API_KEYS=your-api-key \
  -e ADMIN_PASSWORD=your-admin-password \
  -e SPRING_DATA_REDIS_HOST=your-redis-server \
  -e RATELIMITER_SECURITY_IP_WHITELIST= \
  ghcr.io/m4milaad/sentinelflow:2.1.0

# Or build and start it together with Redis from a clone of the repository
cp .env.example .env   # then fill in the values
docker compose up -d
```

### Option 3: Build from Source

```bash
git clone https://github.com/m4milaad/sentinelflow.git
cd sentinelflow
(cd examples/web-dashboard && npm ci && npm run build)   # optional, puts the dashboard into the JAR
./mvnw clean install
java -jar target/sentinelflow-2.1.0.jar
```

## Architecture

```mermaid
flowchart LR
    A[Client application] -->|Rate limit check| B[SentinelFlow :8080]
    B <--> C[(Redis)]
    D[Prometheus] -->|Scrape metrics| B
```

### Rate Limiting Algorithms

The rate limiter supports five different algorithms optimized for different use cases:

#### Token Bucket (Default)
- **Best for**: APIs requiring burst handling with smooth long-term rates
- **Characteristics**: Allows bursts up to capacity, gradual token refill
- **Use cases**: General API rate limiting, user-facing applications

#### Sliding Window
- **Best for**: Consistent rate enforcement with precise timing
- **Characteristics**: Tracks requests within a sliding time window
- **Use cases**: Critical APIs requiring strict rate adherence

#### Fixed Window  
- **Best for**: Memory-efficient rate limiting with predictable resets
- **Characteristics**: Counter resets at fixed intervals, low memory usage
- **Use cases**: High-scale scenarios, simple rate limiting needs

#### Leaky Bucket
- **Best for**: Traffic shaping and consistent output rates
- **Characteristics**: A level that rises with each request and drains at a constant rate; the answer is immediate, requests are not delayed
- **Use cases**: Downstream service protection, SLA compliance, network-like behavior

#### Composite
- **Best for**: Enterprise scenarios requiring multiple simultaneous limits
- **Characteristics**: Combines multiple algorithms with configurable combination logic
- **Use cases**: SaaS platforms (API + bandwidth + compliance), Financial systems (rate + volume + velocity), Multi-tenant hierarchical limits
- **Combination Logic**: ALL_MUST_PASS, ANY_CAN_PASS, WEIGHTED_AVERAGE, HIERARCHICAL_AND, PRIORITY_BASED

**Algorithm Selection**: Configure per key pattern or use runtime configuration to select the optimal algorithm for each use case.

## Examples

### Basic Rate Limiting

```bash
# Check if request is allowed
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "api:user123",
    "apiKey": "your-api-key", 
    "tokens": 1
  }'
```

### Configuration Management

Configuration changes require an admin token. This example uses `jq` to extract the token, which expires after one hour:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/admin/auth/token \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"your-admin-password"}' | jq -r .token)
```

```bash
# Set a limit for one key: 1000 tokens, refilled with 100 tokens per second
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/premium:user123 \
  -H "Content-Type: application/json" \
  -d '{"capacity": 1000, "refillRate": 100}'

# Set a limit for every key that matches a pattern. The longest matching pattern wins.
curl -H "Authorization: Bearer $TOKEN" -X POST 'http://localhost:8080/api/ratelimit/config/patterns/api:free:*' \
  -H "Content-Type: application/json" \
  -d '{"capacity": 100, "refillRate": 1}'

# Show the configuration
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/ratelimit/config
```

> Limits and schedules changed through the API or the dashboard are saved in Redis. They survive a restart, reach
> every instance within 5 seconds and win over `application.properties`, see [CONFIGURATION.md](CONFIGURATION.md).

### Traffic Shaping with Leaky Bucket

```bash
# Configure leaky bucket for downstream service protection
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/patterns/gateway:* \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 50,
    "refillRate": 10,
    "algorithm": "LEAKY_BUCKET"
  }'

# At most 50 requests at once, then 10 per second
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "gateway:payment_service",
    "apiKey": "your-api-key",
    "tokens": 1
  }'

# Database connection pool protection
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/db:connection_pool \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 20,
    "refillRate": 5,
    "algorithm": "LEAKY_BUCKET"
  }'
```

### Composite Rate Limiting

```bash
# Enterprise SaaS with multiple limit types
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "enterprise:customer:123",
    "apiKey": "your-api-key",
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
      "combinationLogic": "ALL_MUST_PASS"
    }
  }'

# Hierarchical user/tenant limits
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "user:john_doe",
    "apiKey": "your-api-key",
    "tokens": 5,
    "algorithm": "COMPOSITE",
    "compositeConfig": {
      "limits": [
        {
          "name": "user_limit",
          "algorithm": "TOKEN_BUCKET",
          "scope": "USER",
          "capacity": 100,
          "refillRate": 10,
          "priority": 1
        },
        {
          "name": "tenant_limit", 
          "algorithm": "SLIDING_WINDOW",
          "scope": "TENANT",
          "capacity": 5000,
          "refillRate": 500,
          "priority": 2
        }
      ],
      "combinationLogic": "HIERARCHICAL_AND"
    }
  }'
```

### Geographic Rate Limiting

Location-aware rate limiting with support for CDN headers and compliance zones:

```bash
# Cloudflare headers for a request from Germany
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "CF-IPCountry: DE" \
  -H "CF-IPContinent: EU" \
  -H "Content-Type: application/json" \
  -d '{
    "key": "api:user:123",
    "apiKey": "your-api-key",
    "tokens": 1
  }'

```

Example response:

```json
{
  "allowed": true,
  "geoInfo": {
    "detectedCountry": "Germany",
    "complianceZone": "GDPR",
    "appliedRule": "geo:DE:GDPR",
    "appliedLimits": {"capacity": 500, "refillRate": 50}
  }
}

```

```bash
# AWS CloudFront headers - US premium tier
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "CloudFront-Viewer-Country: US" \
  -H "Content-Type: application/json" \
  -d '{
    "key": "api:user:456",
    "apiKey": "your-api-key", 
    "tokens": 1
  }'

# Add geographic rules via REST API
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/geographic/rules \
  -H "Content-Type: application/json" \
  -d '{
    "name": "eu-gdpr-compliance",
    "complianceZone": "GDPR",
    "keyPattern": "api:*",
    "limits": {"capacity": 500, "refillRate": 50},
    "priority": 100
  }'

# Manage geographic rules
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/ratelimit/geographic/rules
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/ratelimit/geographic/detect
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/ratelimit/geographic/stats
```

**Geographic Features:**
- **Multi-CDN Support**: Cloudflare, AWS CloudFront, Azure CDN headers
- **Compliance Zones**: Automatic GDPR, CCPA, PIPEDA zone detection  
- **Country/Region Rules**: Flexible geographic rule configuration
- **Fallback Logic**: The normal limits apply when the location is unknown
- **Shared**: Rules are saved in Redis and apply on every instance

### Client Libraries

```java
@GetMapping("/search")
@RateLimited(key = "'search:' + #user")   // 429 with Retry-After over the limit
public List<Result> search(@RequestParam String user) { ... }
```

```js
app.use("/api", limiter.middleware((req) => `user:${req.user.id}`));
```

```python
if not limiter.check(f"user:{user_id}").allowed: ...
```

For Spring Boot, Node.js and Python, see [clients](clients/README.md). They tell a refusal from an outage, and you choose whether calls go through during an outage.

### In the Gateway

NGINX and Envoy can ask SentinelFlow before they pass a request on, see [examples/gateways](examples/gateways/README.md).

## Configuration

### Basic Configuration

The rate limiter supports hierarchical configuration:

1. **Per-key configuration** (highest priority)
2. **Pattern-based configuration** (e.g., `user:*`, `api:v1:*`)
3. **Default configuration** (fallback)

### Application Properties

```properties
# Redis Configuration
spring.data.redis.host=localhost
spring.data.redis.port=6379
spring.data.redis.password=
spring.data.redis.database=0

# Rate Limiter Defaults
ratelimiter.capacity=10
ratelimiter.refillRate=2
ratelimiter.cleanupIntervalMs=60000

# Performance Tuning
spring.data.redis.lettuce.pool.max-active=20
spring.data.redis.lettuce.pool.max-idle=10
spring.data.redis.lettuce.pool.min-idle=5

# Server Configuration
server.port=8080
management.endpoints.web.exposure.include=health,info,prometheus
```

### Environment Variables

```bash
# Production deployment
export SPRING_DATA_REDIS_HOST=redis.production.com
export SPRING_DATA_REDIS_PASSWORD=your-redis-password
export RATELIMITER_CAPACITY=100
export RATELIMITER_REFILLRATE=50
export SERVER_PORT=8080
export SPRING_PROFILES_ACTIVE=production   # refuses to start without the next three
export API_KEYS=key-for-service-a,key-for-service-b
export ADMIN_PASSWORD=your-admin-password
export ADMIN_JWT_SIGNING_KEY=the-same-random-value-on-every-instance
```

### CORS Configuration

Frontend origins are now configured centrally through application properties or environment variables instead of controller annotations.

```properties
ratelimiter.cors.allowed-origins=https://app.example.com,https://admin.example.com
ratelimiter.cors.allowed-origin-patterns=https://*.internal.example.com
ratelimiter.cors.allowed-methods=GET,POST,PUT,DELETE,OPTIONS,PATCH
ratelimiter.cors.allow-credentials=true
```

```bash
export RATELIMITER_CORS_ALLOWED_ORIGINS=https://app.example.com,https://admin.example.com
export RATELIMITER_CORS_ALLOWED_ORIGIN_PATTERNS=https://*.internal.example.com
```

### Dynamic Configuration

Update configuration at runtime via REST API:

```bash
# Update default limits
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/default \
  -H "Content-Type: application/json" \
  -d '{"capacity":20,"refillRate":5}'

# Set limits for specific keys
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/vip_user \
  -H "Content-Type: application/json" \
  -d '{"capacity":200,"refillRate":50}'
```

## API Endpoints

The application provides a comprehensive REST API with the following endpoints:

`/api/ratelimit/check` and `/api/ratelimit/gateway` need an API key. Everything else needs an admin token, except health, `/actuator/prometheus` and the API documentation. Reading needs the role `VIEWER`, changing needs `OPERATOR`.

### Rate Limiting Operations

| Method | Endpoint | Description |
| --- | --- | --- |
| POST | `/api/ratelimit/check` | Check if request is allowed for a key |
| any | `/api/ratelimit/gateway` | The same with headers, for NGINX and Envoy |
| GET | `/api/ratelimit/config` | Get current rate limiter configuration |
| POST | `/api/ratelimit/config/default` | Update default configuration |
| POST | `/api/ratelimit/config/keys/{key}` | Set configuration for specific key |
| POST | `/api/ratelimit/config/patterns/{pattern}` | Set configuration for key pattern |
| DELETE | `/api/ratelimit/config/keys/{key}` | Remove key-specific configuration |
| DELETE | `/api/ratelimit/config/patterns/{pattern}` | Remove pattern configuration |
| POST | `/api/ratelimit/config/reload` | Reload configuration and clear caches |
| GET | `/api/ratelimit/config/stats` | Get configuration statistics |

### Administrative Operations

| Method | Endpoint | Description |
| --- | --- | --- |
| POST | `/admin/auth/token` | Log in and get an admin token |
| GET | `/admin/keys` | List all active rate limiting keys with statistics |
| POST | `/admin/keys/reset?key=` | Give a key its full limit back, its configuration stays |
| GET | `/admin/limits/{key}` | Get current limits for a specific key |
| PUT | `/admin/limits/{key}` | Update limits for a specific key |
| DELETE | `/admin/limits/{key}` | Remove limits for a specific key |

### API Keys, Access Log and Changes

| Method | Endpoint | Description |
| --- | --- | --- |
| GET | `/admin/api-keys` | List the API keys with their usage |
| POST | `/admin/api-keys` | Create an API key |
| PATCH | `/admin/api-keys/{id}` | Turn an API key on or off, or change which rate limit keys it is for |
| DELETE | `/admin/api-keys/{id}` | Delete an API key |
| POST | `/admin/api-keys/{id}/regenerate` | Give an API key a new secret |
| GET | `/admin/api-keys/{id}/usage` | Requests made with an API key in the last 7 days |
| GET | `/admin/access-log` | The latest rate limit checks |
| GET | `/admin/changes` | Who changed what and when |

### Alerts and Blocked Keys

| Method | Endpoint | Description |
| --- | --- | --- |
| GET | `/api/alerts` | List where alerts are sent |
| POST | `/api/alerts` | Send alerts to Slack, Discord or another web address |
| POST | `/api/alerts/{id}/test` | Send a test message |
| DELETE | `/api/alerts/{id}` | Stop sending alerts there |
| GET | `/admin/abuse/blocked` | List the keys blocked by [abuse blocking](#abuse-blocking) |
| POST | `/admin/abuse/unblock?key=` | Unblock a key |

### Analytics

| Method | Endpoint | Description |
| --- | --- | --- |
| GET | `/api/analytics/report?from=&to=` | Traffic in a period |
| GET, POST | `/api/analytics/schedules` | List or add report schedules |
| DELETE | `/api/analytics/schedules/{id}` | Delete a report schedule |
| POST | `/api/analytics/schedules/{id}/run` | Make a scheduled report now |
| GET | `/api/analytics/reports` | The last 100 scheduled reports |
| DELETE | `/api/analytics/reports/{id}` | Delete a report |

### Load Tests

| Method | Endpoint | Description |
| --- | --- | --- |
| POST | `/api/load-tests` | Start a load test |
| GET | `/api/load-tests/current` | The running or latest load test |
| POST | `/api/load-tests/{id}/stop` | Stop a load test |
| GET | `/api/load-tests/results` | The last 30 load tests |
| GET, POST, DELETE | `/api/load-tests/setups` | Saved test setups |

### Performance Monitoring

| Method | Endpoint | Description |
| --- | --- | --- |
| POST | `/api/performance/baseline` | Store performance baseline |
| POST | `/api/performance/regression/analyze` | Analyze performance regression |
| POST | `/api/performance/baseline/store-and-analyze` | Store baseline and analyze |
| GET | `/api/performance/baseline/{testName}` | Get historical baselines |
| GET | `/api/performance/trend/{testName}` | Get performance trend data |
| GET | `/api/performance/health` | Performance monitoring health check |

### Benchmarking

| Method | Endpoint | Description |
| --- | --- | --- |
| POST | `/api/benchmark/run` | Run performance benchmark |
| GET | `/api/benchmark/health` | Benchmark service health check |

### Metrics and Monitoring

| Method | Endpoint | Description |
| --- | --- | --- |
| GET | `/metrics` | Get system metrics |
| GET | `/actuator/health` | Application health status |
| GET | `/actuator/prometheus` | Prometheus-compatible metrics |

### API Documentation

| Method | Endpoint | Description |
| --- | --- | --- |
| GET | `/swagger-ui/index.html` | Interactive API documentation |

## Web Dashboard

The dashboard is part of the server: open [localhost:8080](http://localhost:8080) and sign in with `admin` and your `ADMIN_PASSWORD`. It refreshes the metrics every five seconds. To work on the dashboard itself, see its [guide](examples/web-dashboard/README.md).

**Tech Stack:** React 19 + TypeScript + Vite + Tailwind CSS + shadcn/ui + Recharts

<details>
<summary>Live Monitoring Dashboard</summary>

![Dashboard Live Metrics](examples/web-dashboard/public/screenshots/dashboard-preview.png)

Real-time visualization of rate limiting activity:
- **Traffic**: Requests per second and share of rejected requests over the last 5 minutes
- **Active keys**: How many are within or over their limit, by status, algorithm and limit
- **Busiest keys and latest traffic**: Allowed and rejected requests per key

</details>

<details>
<summary>Load Testing Interface</summary>

![Load Testing Execution](examples/web-dashboard/public/screenshots/load-testing-preview.png)

The server sends itself real requests over HTTP:
- **Settings**: Rate, duration, clients, tokens, timeout, headers and algorithm
- **Patterns**: Steady, ramp, steps, spike and burst
- **Results**: Allowed, rejected and failed requests, response times (50, 95 and 99%), updated every second
- **Setups and history**: Save setups, export the last 30 tests as CSV, stop a test at any time

</details>

<details>
<summary>Configuration Management</summary>

![Configuration CRUD](examples/web-dashboard/public/screenshots/configuration-preview.png)

Manage rate limiter configurations dynamically:
- **Key-based Configs**: Per-key limits with exact matching
- **Pattern-based Configs**: Wildcard patterns (e.g., `user:*`, `api:*`)
- **Algorithm Selection**: Switch between Token Bucket, Sliding Window, Fixed Window, Leaky Bucket, Composite
- **Templates**: Limits for e-commerce, API gateways, SaaS platforms and mobile apps
- **Import and export**: CSV and JSON, with a preview before anything changes
- **Live Updates**: Changes apply to the next request

</details>

<details>
<summary>Keys</summary>

![Keys](examples/web-dashboard/public/screenshots/api-keys-preview.png)

- **API keys**: Create, regenerate, disable and delete, one by one or several at once. Requests per API key as a chart
- **Active keys**: Every limited key with its limit, allowed and rejected requests, and a button that resets its counter
- **Access log**: The latest checks with outcome, key, API key and address, exportable as CSV
- **Restricted API keys**: An API key can be limited to some rate limit keys, such as `shop:*`
- **Expiry**: A warning in the last week of an API key, also on the first page

</details>

<details>
<summary>Analytics & Trends</summary>

![Analytics Trends](examples/web-dashboard/public/screenshots/analytics-preview.png)

Real traffic of the last 70 days, stored in Redis:
- **Requests over time**: Hour, day, week, month or a custom period
- **Algorithms, busiest keys and keys that need attention**
- **Exports**: CSV and JSON
- **Scheduled reports**: Every day, week or month, made by the server and downloaded here

</details>

<details>
<summary>Algorithm Comparison</summary>

![Algorithms Education](examples/web-dashboard/public/screenshots/algorithms-preview.png)

Educational page for understanding rate limiting algorithms:
- **Interactive Visualizations**: See how Token Bucket, Sliding Window, Fixed Window, and Leaky Bucket work
- **Real-time Simulation**: Adjust parameters and observe behavior changes
- **Use Case Guidance**: When to use each algorithm (burst tolerance, strict enforcement, memory efficiency, traffic shaping, multi-algorithm composition)
- **Performance Comparison**: Memory usage, accuracy, implementation complexity

</details>

<details>
<summary>Alerts and Blocked Keys</summary>

- **Alerts**: A message in Slack, Discord or elsewhere when a key keeps hitting its limit, an API key is about to expire, or Redis is lost
- **Blocked**: Who is blocked by abuse blocking, why and until when, with a button to unblock

</details>

## Monitoring & Observability

### Built-in Metrics

`GET /actuator/prometheus` returns metrics for Prometheus. It is public, so do not expose it to the internet.

```bash
curl -s http://localhost:8080/actuator/prometheus | grep sentinel_
```

`GET /metrics` returns the allowed and denied counts per key as JSON and needs an admin token.

### Health Checks

```bash
curl http://localhost:8080/actuator/health
```

### Key Metrics

- `sentinel_requests_allowed_total` - Allowed requests
- `sentinel_requests_denied_total` - Denied requests
- `sentinel_requests_would_block_total` - Requests that a limit in test mode would have denied
- `sentinel_active_keys` - Keys with a counter on this instance
- `sentinel_redis_connected` - 1 if Redis is reachable, 0 if this instance counts in its own memory

## Security

### API Key Authentication

```bash
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "user:123",
    "tokens": 1,
    "apiKey": "your-api-key"
  }'
```

Create API keys on the Keys page of the dashboard, or set them with `API_KEYS` (comma-separated). Created keys are stored in Redis as SHA-256 fingerprints and can be disabled, regenerated and deleted without a restart. Without any key, every check is refused.

An API key can be restricted to some rate limit keys, such as `shop:*`, so that one leaked key cannot use up the limits of other services.

The latest 10,000 checks are logged with the caller address. `ACCESS_LOG_MAX_ENTRIES=0` turns that off.

### Admin Login

The first admin comes from `ADMIN_USERNAME` (default `admin`) and `ADMIN_PASSWORD`. Without a password, a random one is generated and written to the log once. Add more users with a role (`VIEWER`, `OPERATOR`, `SUPER_ADMIN`) and a BCrypt hash:

```properties
sentinel.security.admin.users[0].username=ops
sentinel.security.admin.users[0].password-hash=$2a$10$...
sentinel.security.admin.users[0].roles=OPERATOR
```

Tokens are signed with `ADMIN_JWT_SIGNING_KEY` (at least 32 bytes). Use the same value on every instance.

Every change by an admin is recorded: see the Changes page of the dashboard, `/admin/changes`, or the log.

### Behind a Proxy

`X-Forwarded-For` is ignored by default because any client can send it. If the service is only reachable through your own proxy, set `server.forward-headers-strategy=native`.

### Abuse Blocking

`sentinel.abuse-mitigation.enabled=true` blocks a key for some minutes when its request rate jumps far above what is normal for it. It is off by default because legitimate spikes can match too. The Blocked page of the dashboard lists the blocked keys and can unblock them.

### IP Address Filtering

By default only `127.0.0.1` and `::1` may call the service, except in the `docker` and `production` profiles.

Configure IP whitelist/blacklist in `application.properties`:

```properties
ratelimiter.security.ip.whitelist=192.168.1.0/24,10.0.0.0/8
ratelimiter.security.ip.blacklist=192.168.1.100
```

### When Redis Fails

By default each instance then counts in its own memory, and goes back to Redis once it recovers. `ratelimiter.redis.on-failure=ALLOW` or `BLOCK` lets everything through or refuses everything instead.

## Production Deployment

### Docker Environment

```yaml
# docker-compose.yml
version: '3.8'
services:
  rate-limiter:
    image: ghcr.io/m4milaad/sentinelflow:2.1.0
    ports:
      - "8080:8080"
    environment:
      - SPRING_PROFILES_ACTIVE=production
      - SPRING_DATA_REDIS_HOST=redis
      - RATELIMITER_CAPACITY=100
      - API_KEYS=${API_KEYS}
      - ADMIN_PASSWORD=${ADMIN_PASSWORD}
      - ADMIN_JWT_SIGNING_KEY=${ADMIN_JWT_SIGNING_KEY}
    depends_on:
      - redis
      
  redis:
    image: redis:8-alpine
```

### Kubernetes Deployment

The manifests are in [k8s/](k8s/README.md):

```bash
cp k8s/environments/prod/secrets.env.example k8s/environments/prod/secrets.env   # then fill in the values
kubectl apply -k k8s/environments/prod
```

### Performance Recommendations

- **Memory**: 1 GB for the container is enough for the [benchmark](PERFORMANCE.md) with 100,000 keys
- **CPU**: The CPU is what limits the speed, so add cores or instances
- **Redis**: Use a dedicated Redis with persistence and the policy `volatile-lru`; `allkeys-lru` could delete API keys, limits and history
- **Load Balancing**: Multiple instances share state via Redis
- **Monitoring**: Set up alerts for P95 latency >5ms and error rate >1%

## Performance Benchmarks

One instance with Redis, measured on 27 December 2026 with [`benchmark/run.sh`](benchmark/run.sh) on a laptop with an Intel i7-13650HX. SentinelFlow had 4 CPU threads and 1 GB of memory, Redis 2, and the load generator 4.

| Keys | Requests per second | Half of the answers within | 99% within |
| --- | --- | --- | --- |
| 1 (over its limit, all refused) | 20,350 | 2.7 ms | 14.9 ms |
| 1,000 | 19,568 | 2.8 ms | 18.5 ms |
| 100,000 | 20,224 | 2.8 ms | 16.4 ms |

This is with 64 connections that ask without a pause. Repeated runs were between 14,000 and 20,000, as the laptop slows down when it gets warm. Measure your own hardware: the script needs only Docker. How the speed grows with more instances has not been measured. See [PERFORMANCE.md](PERFORMANCE.md).

## Testing

### Running Tests

```bash
# Run all tests (includes integration tests with Testcontainers)
./mvnw test

# Run specific test suites
./mvnw test -Dtest=TokenBucketTest
./mvnw test -Dtest=RateLimitControllerIntegrationTest

# Run load tests
./mvnw test -Dtest=PerformanceTest

# Dashboard tests, in examples/web-dashboard
npm run test:coverage
```

The [CI/CD guide](CI-CD.md) lists every check, how to run it locally and what blocks a merge.

### Load Testing

```bash
# Needs a running service that accepts the API key "api-key-1", see LOAD-TESTING.md
export LOAD_TEST_ADMIN_TOKEN=$TOKEN
./mvnw gatling:test -Dgatling.simulationClass=io.sentinelflow.loadtest.BasicLoadTest
```

### Integration Testing

The project includes comprehensive integration tests using Testcontainers:

- **Redis Integration**: Automatic Redis container startup
- **API Testing**: Full REST API validation
- **Concurrency Testing**: Multi-threaded rate limit verification
- **Performance Testing**: Latency and throughput validation

## Development

### Building from Source

```bash
# Build JAR
./mvnw clean package

# Run tests (requires Docker for integration tests)
./mvnw test

# Report on code style
./mvnw checkstyle:checkstyle
```

### Development Setup

```bash
# Clone the repository
git clone https://github.com/m4milaad/sentinelflow.git
cd sentinelflow

# Install Java 25 (required)
sudo apt update && sudo apt install -y openjdk-25-jdk

# Verify Java version
java -version  # Should show OpenJDK 25.x.x

# Run tests to verify setup
./mvnw clean test
```

### Code Quality

- **Code Style**: `./mvnw checkstyle:checkstyle` writes a report
- **Test Coverage**: At least 80% of lines and 70% of branches, and every new line
- **Performance**: Load test critical paths before major changes
- **Documentation**: Update README and JavaDoc for public APIs

## Contributing

We welcome contributions! Please see our [Contributing Guide](CONTRIBUTING.md) for details.

1. Fork the repository
2. Create a feature branch
3. Add tests for new functionality
4. Ensure all tests pass
5. Update documentation
6. Submit a pull request

## Documentation

### API Documentation
- **[Interactive API Documentation](http://localhost:8080/swagger-ui/index.html)** - Swagger UI (when running)
- **[OpenAPI Specification](http://localhost:8080/v3/api-docs)** - Machine-readable API spec (when running)
- **[Complete API Reference](docs/API.md)** - Comprehensive API documentation with examples

### Usage Examples
- **[Client Libraries](clients/README.md)** - Spring Boot, Node.js and Python
- **[Gateways](examples/gateways/README.md)** - NGINX and Envoy
- **[Java](docs/examples/java-client.md)** - A client written by hand, with WebClient
- **[Python](docs/examples/python-client.md)** - A client written by hand, for Flask and FastAPI
- **[Node.js](docs/examples/nodejs-client.md)** - A client written by hand, with axios
- **[Go Client](docs/examples/go-client.md)** - Native HTTP client with middleware
- **[cURL Examples](docs/examples/curl-examples.md)** - Command-line testing

### Architecture & Design
- **[Architecture Decision Records](docs/adr/README.md)** - Design decisions and rationale
- **[Rate Limiting Algorithms](docs/adr/001-token-bucket-algorithm.md)** - Algorithm comparison and selection
- **[Fixed Window Algorithm](docs/adr/003-fixed-window-algorithm.md)** - Fixed Window implementation details
- **[Redis Integration](docs/adr/002-redis-distributed-state.md)** - Distributed state design
- **[Adaptive Rate Limiting](docs/adr/006-adaptive-rate-limiting.md)** - Rule-based automatic adjustment

### Advanced Features
- **[Adaptive Rate Limiting Guide](docs/ADAPTIVE_RATE_LIMITING.md)** - Automatic limit adjustment
- **[Geographic Rate Limiting](docs/GEOGRAPHIC_RATE_LIMITING.md)** - Location-aware rate limits

### Deployment & Operations
- **[Deployment Guide](docs/deployment/README.md)** - Docker, Kubernetes, and production deployment
- **[Configuration Guide](CONFIGURATION.md)** - Detailed configuration options
- **[Docker Usage](DOCKER.md)** - Container deployment instructions
- **[Performance Guide](PERFORMANCE.md)** - Optimization and tuning
- **[Load Testing Guide](LOAD-TESTING.md)** - Benchmarking and performance testing


- **[API Documentation](docs/API.md)** - Complete REST API reference
- **[Configuration Guide](CONFIGURATION.md)** - Detailed configuration options
- **[Performance Tuning](PERFORMANCE.md)** - Optimization guidelines
- **[Runbook](docs/runbook/README.md)** - Common issues and solutions

## Development with AI

This project was developed with assistance from **GitHub Copilot**, which helped accelerate development while maintaining high standards for code quality, testing, and documentation.

## License

This project is licensed under the MIT License - see the [LICENSE.md](LICENSE.md) file for details.

## Acknowledgments

Based on [distributed-rate-limiter](https://github.com/uppnrise/distributed-rate-limiter) by Burhanettin Nacar.

- **Spring Boot Team** - For the excellent framework
- **Redis Labs** - For the high-performance data store
- **Testcontainers** - For making integration testing seamless
- **Open Source Community** - For inspiration and feedback

## Support

- **Documentation**: Check the [docs/](docs/) directory for comprehensive guides
- **Issues**: Report bugs and request features via [GitHub Issues](https://github.com/m4milaad/sentinelflow/issues)
- **Examples**: See [docs/examples/](docs/examples/) for integration examples

