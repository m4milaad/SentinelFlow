<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo-light.svg" alt="SentinelFlow" width="480">
</picture>

# 🚀 SentinelFlow

**High-performance, Redis-backed rate limiter service with multiple algorithms and REST API**

[![Java](https://img.shields.io/badge/Java-25-orange.svg)](https://openjdk.java.net/projects/jdk/25/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2.1-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![Redis](https://img.shields.io/badge/Redis-8.x-red.svg)](https://redis.io/)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE.md)
[![Build Status](https://github.com/m4milaad/sentinelflow/workflows/CI%2FCD%20Pipeline/badge.svg)](https://github.com/m4milaad/sentinelflow/actions)

[📦 Download](#-installation) • [📖 Documentation](#-documentation) • [🚀 Quick Start](#-quick-start) • [💡 Examples](#-examples)

</div>

---

## 🎯 Overview

A production-ready sentinelflow supporting **five algorithms** (Token Bucket, Sliding Window, Fixed Window, Leaky Bucket, and Composite) with Redis backing for high-performance API protection. Perfect for microservices, SaaS platforms, and any application requiring sophisticated rate limiting with algorithm flexibility, multi-dimensional limits, and traffic shaping capabilities.

### ✨ Key Features

- 🏃‍♂️ **High Performance**: 50,000+ requests/second with <2ms P95 latency
- 🎯 **Five Algorithms**: Token Bucket, Sliding Window, Fixed Window, Leaky Bucket, and Composite for multi-algorithm traffic shaping
- 🤖 **Adaptive Rate Limiting**: Rule-based automatic limit adjustment based on traffic patterns and system health (NEW!)
- 🌍 **Geographic Rate Limiting**: Location-aware rate limits with CDN header support and compliance zone management
- 🌐 **Distributed**: Redis-backed for multi-instance deployments
- ⚡ **Production Ready**: Comprehensive monitoring, health checks, and observability
- 🛡️ **Thread Safe**: Concurrent request handling with atomic operations
- 📊 **Rich Metrics**: Built-in Prometheus metrics and performance monitoring
- 🧪 **Thoroughly Tested**: 511+ tests including integration and load testing
- 🐳 **Container Ready**: Docker support with multi-stage builds
- 🔧 **Flexible Configuration**: Per-key limits, burst handling, and dynamic rules

### 📊 Performance Characteristics

| Metric | Value |
|--------|--------|
| **Throughput** | 50,000+ RPS |
| **Latency P95** | <2ms |
| **Memory Usage** | ~200MB baseline + buckets |
| **Redis Ops** | 2-3 per rate limit check |
| **CPU Usage** | <5% at 10K RPS |

---

## 📚 Documentation

### API Documentation
- **[Interactive API Documentation](http://localhost:8080/swagger-ui/index.html)** - Swagger UI (when running)
- **[OpenAPI Specification](http://localhost:8080/v3/api-docs)** - Machine-readable API spec (when running)
- **[Complete API Reference](docs/API.md)** - Comprehensive API documentation with examples

### 🎨 Interactive Web Dashboard

A modern, real-time React-based dashboard for monitoring and managing your sentinelflow.

<div align="center">

**[📖 Full Dashboard Documentation](examples/web-dashboard/README.md)** • **[🚀 Quick Start](examples/web-dashboard/README.md#-quick-start)** • **[🎬 Live Demo](#-dashboard-screenshots)**

![Dashboard Overview](examples/web-dashboard/public/screenshots/dashboard-preview.png)

</div>

**Features:**
- **📊 Real-time Monitoring** - Live metrics with 5-second updates from backend
- **🎯 Algorithm Comparison** - Interactive simulation of Token Bucket, Sliding Window, Fixed Window, and Leaky Bucket
- **📈 Load Testing** - Real requests with traffic patterns, latency percentiles and saved setups
- **⚙️ Configuration Management** - Global, per-key, and pattern-based limits, templates, CSV and JSON import
- **🔑 Keys** - Create, regenerate, disable and delete API keys, usage charts and access log
- **📉 Analytics** - 70 days of traffic history, custom periods, exports and scheduled reports

**Tech Stack:** React 19 + TypeScript + Vite + Tailwind CSS + shadcn/ui + Recharts

**Quick Start:**
```bash
# Terminal 1: Start backend
./mvnw spring-boot:run

# Terminal 2: Start dashboard
cd examples/web-dashboard
npm install && npm run dev
# Open http://localhost:5173
```

See **[Dashboard README](examples/web-dashboard/README.md)** for complete setup instructions and architecture details.

### Usage Examples
- **[Java/Spring Boot Integration](docs/examples/java-client.md)** - Complete integration example
- **[Python Client](docs/examples/python-client.md)** - Flask/FastAPI integration
- **[Node.js Client](docs/examples/nodejs-client.md)** - Express.js middleware
- **[Go Client](docs/examples/go-client.md)** - Native HTTP client with middleware
- **[cURL Examples](docs/examples/curl-examples.md)** - Command-line testing

### Architecture & Design
- **[Architecture Decision Records](docs/adr/README.md)** - Design decisions and rationale
- **[Rate Limiting Algorithms](docs/adr/001-token-bucket-algorithm.md)** - Algorithm comparison and selection
- **[Fixed Window Algorithm](docs/adr/003-fixed-window-algorithm.md)** - Fixed Window implementation details
- **[Redis Integration](docs/adr/002-redis-distributed-state.md)** - Distributed state design
- **[Adaptive Rate Limiting](docs/adr/006-adaptive-rate-limiting.md)** - Rule-based automatic adjustment (NEW!)

### Advanced Features
- **[Adaptive Rate Limiting Guide](docs/ADAPTIVE_RATE_LIMITING.md)** - Automatic limit adjustment (NEW!)
- **[Geographic Rate Limiting](docs/GEOGRAPHIC_RATE_LIMITING.md)** - Location-aware rate limits

### Deployment & Operations
- **[Deployment Guide](docs/deployment/README.md)** - Docker, Kubernetes, and production deployment
- **[Configuration Guide](CONFIGURATION.md)** - Detailed configuration options
- **[Docker Usage](DOCKER.md)** - Container deployment instructions
- **[Performance Guide](PERFORMANCE.md)** - Optimization and tuning
- **[Load Testing Guide](LOAD-TESTING.md)** - Benchmarking and performance testing

---

## 📸 Dashboard Screenshots

The web dashboard provides a comprehensive interface for monitoring and managing the rate limiter. Below are the key pages:

### 📊 Live Monitoring Dashboard
![Dashboard Live Metrics](examples/web-dashboard/public/screenshots/dashboard-preview.png)

Real-time visualization of rate limiting activity:
- **Traffic**: Requests per second and share of rejected requests over the last 5 minutes
- **Active keys**: How many are within or over their limit, by status, algorithm and limit
- **Busiest keys and latest traffic**: Allowed and rejected requests per key

### 🧪 Load Testing Interface
![Load Testing Execution](examples/web-dashboard/public/screenshots/load-testing-preview.png)

The server sends itself real requests over HTTP:
- **Settings**: Rate, duration, clients, tokens, timeout, headers and algorithm
- **Patterns**: Steady, ramp, steps, spike and burst
- **Results**: Allowed, rejected and failed requests, response times (50, 95 and 99%), updated every second
- **Setups and history**: Save setups, export the last 30 tests as CSV, stop a test at any time

### ⚙️ Configuration Management
![Configuration CRUD](examples/web-dashboard/public/screenshots/configuration-preview.png)

Manage rate limiter configurations dynamically:
- **Key-based Configs**: Per-key limits with exact matching
- **Pattern-based Configs**: Wildcard patterns (e.g., `user:*`, `api:*`)
- **Algorithm Selection**: Switch between Token Bucket, Sliding Window, Fixed Window, Leaky Bucket, Composite
- **Templates**: Limits for e-commerce, API gateways, SaaS platforms and mobile apps
- **Import and export**: CSV and JSON, with a preview before anything changes
- **Live Updates**: Changes apply to the next request

### 🔑 Keys
![Keys](examples/web-dashboard/public/screenshots/api-keys-preview.png)

- **API keys**: Create, regenerate, disable and delete, one by one or several at once. Requests per API key as a chart
- **Active keys**: Every limited key with its limit, allowed and rejected requests
- **Access log**: The latest checks with outcome, key, API key and address, exportable as CSV

### 📈 Analytics & Trends
![Analytics Trends](examples/web-dashboard/public/screenshots/analytics-preview.png)

Real traffic of the last 70 days, stored in Redis:
- **Requests over time**: Hour, day, week, month or a custom period
- **Algorithms, busiest keys and keys that need attention**
- **Exports**: CSV and JSON
- **Scheduled reports**: Every day, week or month, made by the server and downloaded here

### 🧮 Algorithm Comparison
![Algorithms Education](examples/web-dashboard/public/screenshots/algorithms-preview.png)

Educational page for understanding rate limiting algorithms:
- **Interactive Visualizations**: See how Token Bucket, Sliding Window, Fixed Window, and Leaky Bucket work
- **Real-time Simulation**: Adjust parameters and observe behavior changes
- **Use Case Guidance**: When to use each algorithm (burst tolerance, strict enforcement, memory efficiency, traffic shaping, multi-algorithm composition)
- **Performance Comparison**: Memory usage, accuracy, implementation complexity

---

## 📦 Installation

### Option 1: Download JAR (Recommended)

```bash
# Download the latest release
wget https://github.com/m4milaad/sentinelflow/releases/download/v1.4.0/sentinelflow-1.4.0.jar

# Verify checksum (optional)
wget https://github.com/m4milaad/sentinelflow/releases/download/v1.4.0/sentinelflow-1.4.0.jar.sha256
sha256sum -c sentinelflow-1.4.0.jar.sha256
```

### Option 2: Docker

```bash
# Run the image directly
docker run -p 8080:8080 \
  -e API_KEYS=your-api-key \
  -e ADMIN_PASSWORD=your-admin-password \
  -e SPRING_DATA_REDIS_HOST=your-redis-server \
  -e RATELIMITER_SECURITY_IP_WHITELIST= \
  ghcr.io/m4milaad/sentinelflow:1.4.0

# Or build and start it together with Redis from a clone of the repository
cp .env.example .env   # then fill in the values
docker compose up -d
```

### Option 3: Build from Source

```bash
git clone https://github.com/m4milaad/sentinelflow.git
cd sentinelflow
./mvnw clean install
java -jar target/sentinelflow-1.4.0.jar
```

---

## 🚀 Quick Start

### Prerequisites

- **Java 25+** (OpenJDK or Oracle JDK)
- **Redis server** (local or remote)
- **2GB RAM minimum** for production usage

### 1. Start the Application

```bash
export API_KEYS=your-api-key               # comma-separated; clients send one of them as "apiKey"
export ADMIN_PASSWORD=your-admin-password  # login for the dashboard and the management API
export ADMIN_JWT_SIGNING_KEY=$(openssl rand -hex 32)

# Simple startup (Redis on localhost:6379; without Redis each instance counts in its own memory)
java -jar sentinelflow-1.4.0.jar

# With external Redis
java -jar sentinelflow-1.4.0.jar \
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

#### Option A: Using the Web Dashboard (Recommended)

```bash
# Start the backend (if not already running)
java -jar sentinelflow-1.4.0.jar

# In a new terminal, start the dashboard
cd examples/web-dashboard
npm install && npm run dev
# Dashboard available at http://localhost:5173
```

Sign in with `admin` and your `ADMIN_PASSWORD`. The dashboard provides:
- 📊 Real-time monitoring and metrics
- 🔧 Interactive algorithm testing
- ⚙️ Visual configuration management
- 🧪 Built-in load testing suite

#### Option B: Using cURL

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
  "allowed": true
}
```

The status is `200` if the request is allowed and `429` if the limit is used up.

### 🌐 Access Points

The application will be available at:
- **API**: http://localhost:8080
- **Web Dashboard**: http://localhost:5173 (when running `npm run dev` in `examples/web-dashboard/`)
- **Swagger UI**: http://localhost:8080/swagger-ui/index.html
- **Health Check**: http://localhost:8080/actuator/health
- **Metrics**: http://localhost:8080/actuator/prometheus

---

## 💡 Examples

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

Everything except `/api/ratelimit/check` needs an admin token, which is valid for one hour:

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

### Composite Rate Limiting (**NEW**)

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

### Geographic Rate Limiting (**NEW**)

Location-aware rate limiting with support for CDN headers and compliance zones:

```bash
# CloudFlare CDN headers - automatic GDPR compliance
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "CF-IPCountry: DE" \
  -H "CF-IPContinent: EU" \
  -H "Content-Type: application/json" \
  -d '{
    "key": "api:user:123",
    "apiKey": "your-api-key",
    "tokens": 1
  }'

# Response includes geographic info
{
  "allowed": true,
  "geoInfo": {
    "detectedCountry": "Germany",
    "complianceZone": "GDPR",
    "appliedRule": "geo:DE:GDPR",
    "appliedLimits": {"capacity": 500, "refillRate": 50}
  }
}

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
- **Multi-CDN Support**: CloudFlare, AWS CloudFront, Azure CDN headers
- **Compliance Zones**: Automatic GDPR, CCPA, PIPEDA zone detection  
- **Country/Region Rules**: Flexible geographic rule configuration
- **Fallback Logic**: Graceful degradation when location cannot be determined
- **Performance**: <2ms additional latency for geolocation

### Spring Boot Integration

```java
// Integration example with Spring Boot
@RestController
public class ProtectedController {
    
    @Autowired
    private RateLimitService rateLimitService;
    
    @GetMapping("/api/data")
    public ResponseEntity<?> getData(HttpServletRequest request) {
        String userId = extractUserId(request);
        
        RateLimitResponse response = rateLimitService.checkLimit(
            "api:user:" + userId, 1
        );
        
        if (!response.isAllowed()) {
            return ResponseEntity.status(429)
                .header("X-RateLimit-Remaining", "0")
                .header("X-RateLimit-Reset", response.getResetTimeSeconds().toString())
                .body("Rate limit exceeded");
        }
        
        return ResponseEntity.ok(fetchData(userId));
    }
}
```

---

## 🏗️ Architecture

### System Architecture

```
┌─────────────────┐    ┌─────────────────┐    ┌─────────────────┐
│   Client App    │───▶│  Rate Limiter   │───▶│     Redis       │
│                 │    │   (Port 8080)   │    │   (Distributed  │
│                 │    │                 │    │     State)      │
└─────────────────┘    └─────────────────┘    └─────────────────┘
                                │
                                ▼
                       ┌─────────────────┐
                       │   Monitoring    │
                       │   & Metrics     │
                       │  (Prometheus)   │
                       └─────────────────┘
```

### Rate Limiting Algorithms

The rate limiter supports five different algorithms optimized for different use cases:

#### 🪣 Token Bucket (Default)
- **Best for**: APIs requiring burst handling with smooth long-term rates
- **Characteristics**: Allows bursts up to capacity, gradual token refill
- **Use cases**: General API rate limiting, user-facing applications

#### 🌊 Sliding Window
- **Best for**: Consistent rate enforcement with precise timing
- **Characteristics**: Tracks requests within a sliding time window
- **Use cases**: Critical APIs requiring strict rate adherence

#### 🕐 Fixed Window  
- **Best for**: Memory-efficient rate limiting with predictable resets
- **Characteristics**: Counter resets at fixed intervals, low memory usage
- **Use cases**: High-scale scenarios, simple rate limiting needs

#### 🚰 Leaky Bucket
- **Best for**: Traffic shaping and consistent output rates
- **Characteristics**: A level that rises with each request and drains at a constant rate; the answer is immediate, requests are not delayed
- **Use cases**: Downstream service protection, SLA compliance, network-like behavior

#### 🔄 Composite (**NEW**)
- **Best for**: Enterprise scenarios requiring multiple simultaneous limits
- **Characteristics**: Combines multiple algorithms with configurable combination logic
- **Use cases**: SaaS platforms (API + bandwidth + compliance), Financial systems (rate + volume + velocity), Multi-tenant hierarchical limits
- **Combination Logic**: ALL_MUST_PASS, ANY_CAN_PASS, WEIGHTED_AVERAGE, HIERARCHICAL_AND, PRIORITY_BASED

**Algorithm Selection**: Configure per key pattern or use runtime configuration to select the optimal algorithm for each use case.

---

## 🔧 Configuration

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

---

## 🛡️ API Endpoints

The application provides a comprehensive REST API with the following endpoints:

`/api/ratelimit/check` needs an API key in the body. Everything else needs an admin token, except health, `/actuator/prometheus` and the API documentation. Reading needs the role `VIEWER`, changing needs `OPERATOR`.

### Rate Limiting Operations
- `POST /api/ratelimit/check` - Check if request is allowed for a key
- `GET /api/ratelimit/config` - Get current rate limiter configuration
- `POST /api/ratelimit/config/default` - Update default configuration
- `POST /api/ratelimit/config/keys/{key}` - Set configuration for specific key
- `POST /api/ratelimit/config/patterns/{pattern}` - Set configuration for key pattern
- `DELETE /api/ratelimit/config/keys/{key}` - Remove key-specific configuration
- `DELETE /api/ratelimit/config/patterns/{pattern}` - Remove pattern configuration
- `POST /api/ratelimit/config/reload` - Reload configuration and clear caches
- `GET /api/ratelimit/config/stats` - Get configuration statistics

### Administrative Operations
- `POST /admin/auth/token` - Log in and get an admin token
- `GET /admin/keys` - List all active rate limiting keys with statistics
- `GET /admin/limits/{key}` - Get current limits for a specific key
- `PUT /admin/limits/{key}` - Update limits for a specific key
- `DELETE /admin/limits/{key}` - Remove limits for a specific key

### API Keys and Access Log
- `GET /admin/api-keys` - List the API keys with their usage
- `POST /admin/api-keys` - Create an API key
- `PATCH /admin/api-keys/{id}` - Turn an API key on or off
- `DELETE /admin/api-keys/{id}` - Delete an API key
- `POST /admin/api-keys/{id}/regenerate` - Give an API key a new secret
- `GET /admin/api-keys/{id}/usage` - Requests made with an API key in the last 7 days
- `GET /admin/access-log` - The latest rate limit checks

### Analytics
- `GET /api/analytics/report?from=&to=` - Traffic in a period
- `GET`, `POST /api/analytics/schedules` - List or add report schedules
- `DELETE /api/analytics/schedules/{id}` - Delete a report schedule
- `POST /api/analytics/schedules/{id}/run` - Make a scheduled report now
- `GET /api/analytics/reports` - The last 100 scheduled reports
- `DELETE /api/analytics/reports/{id}` - Delete a report

### Load Tests
- `POST /api/load-tests` - Start a load test
- `GET /api/load-tests/current` - The running or latest load test
- `POST /api/load-tests/{id}/stop` - Stop a load test
- `GET /api/load-tests/results` - The last 30 load tests
- `GET`, `POST`, `DELETE /api/load-tests/setups` - Saved test setups

### Performance Monitoring
- `POST /api/performance/baseline` - Store performance baseline
- `POST /api/performance/regression/analyze` - Analyze performance regression
- `POST /api/performance/baseline/store-and-analyze` - Store baseline and analyze
- `GET /api/performance/baseline/{testName}` - Get historical baselines
- `GET /api/performance/trend/{testName}` - Get performance trend data
- `GET /api/performance/health` - Performance monitoring health check

### Benchmarking
- `POST /api/benchmark/run` - Run performance benchmark
- `GET /api/benchmark/health` - Benchmark service health check

### Metrics and Monitoring
- `GET /metrics` - Get system metrics
- `GET /actuator/health` - Application health status
- `GET /actuator/prometheus` - Prometheus-compatible metrics

### API Documentation
- `GET /swagger-ui/index.html` - Interactive API documentation
- `GET /v3/api-docs` - OpenAPI specification (JSON)

---

## 📊 Monitoring & Observability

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
- `sentinel_active_keys` - Keys with a counter on this instance
- `sentinel_redis_connected` - 1 if Redis is reachable, 0 if this instance counts in its own memory

---

## 🛡️ Security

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

The latest 10,000 checks are logged with the caller address. `ACCESS_LOG_MAX_ENTRIES=0` turns that off.

### Admin Login

The first admin comes from `ADMIN_USERNAME` (default `admin`) and `ADMIN_PASSWORD`. Without a password, a random one is generated and written to the log once. Add more users with a role (`VIEWER`, `OPERATOR`, `SUPER_ADMIN`) and a BCrypt hash:

```properties
sentinel.security.admin.users[0].username=ops
sentinel.security.admin.users[0].password-hash=$2a$10$...
sentinel.security.admin.users[0].roles=OPERATOR
```

Tokens are signed with `ADMIN_JWT_SIGNING_KEY` (at least 32 bytes). Use the same value on every instance.

### Behind a Proxy

`X-Forwarded-For` is ignored by default because any client can send it. If the service is only reachable through your own proxy, set `server.forward-headers-strategy=native`.

### Abuse Blocking

`sentinel.abuse-mitigation.enabled=true` blocks a key for some minutes when its request rate jumps far above what is normal for it. It is off by default because legitimate spikes can match too.

### IP Address Filtering

By default only `127.0.0.1` and `::1` may call the service, except in the `docker` and `production` profiles.

Configure IP whitelist/blacklist in `application.properties`:

```properties
ratelimiter.security.ip.whitelist=192.168.1.0/24,10.0.0.0/8
ratelimiter.security.ip.blacklist=192.168.1.100
```

---

## 🚀 Production Deployment

### Docker Environment

```yaml
# docker-compose.yml
version: '3.8'
services:
  rate-limiter:
    image: ghcr.io/m4milaad/sentinelflow:1.4.0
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

- **Memory**: Allocate 512MB-1GB depending on bucket count
- **CPU**: 1-2 cores recommended for high-throughput scenarios
- **Redis**: Use a dedicated Redis with persistence and the policy `volatile-lru`; `allkeys-lru` could delete API keys, limits and history
- **Load Balancing**: Multiple instances share state via Redis
- **Monitoring**: Set up alerts for P95 latency >5ms and error rate >1%

---

## 📈 Performance Benchmarks

### Throughput Benchmarks

| Scenario | RPS | Latency P95 | CPU Usage | Memory Usage |
|----------|-----|-------------|-----------|--------------|
| Single Key | 52,000 | 1.8ms | 45% | 250MB |
| 1K Keys | 48,000 | 2.1ms | 52% | 380MB |
| 10K Keys | 45,000 | 2.8ms | 58% | 650MB |
| 100K Keys | 40,000 | 3.2ms | 65% | 1.2GB |

### Scaling Characteristics

- **Horizontal Scaling**: Linear scaling with Redis cluster
- **Memory Usage**: ~8KB per active bucket
- **Redis Operations**: 2-3 operations per rate limit check
- **Network Overhead**: <1KB per request/response

---

## 🧪 Testing

### Running Tests

```bash
# Run all tests (includes integration tests with Testcontainers)
./mvnw test

# Run specific test suites
./mvnw test -Dtest=TokenBucketTest
./mvnw test -Dtest=RateLimitControllerIntegrationTest

# Run load tests
./mvnw test -Dtest=PerformanceTest
```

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

---

## 🏗️ Development

### Building from Source

```bash
# Build JAR
./mvnw clean package

# Run tests (requires Docker for integration tests)
./mvnw test

# Check code style
./mvnw checkstyle:check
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

- **Code Style**: Run `./mvnw checkstyle:check` before committing
- **Test Coverage**: Maintain >80% coverage (currently >85%)
- **Performance**: Load test critical paths before major changes
- **Documentation**: Update README and JavaDoc for public APIs

---

## 🤝 Contributing

We welcome contributions! Please see our [Contributing Guide](CONTRIBUTING.md) for details.

1. Fork the repository
2. Create a feature branch
3. Add tests for new functionality
4. Ensure all tests pass
5. Update documentation
6. Submit a pull request

---

## 📚 Resources

- **[API Documentation](docs/API.md)** - Complete REST API reference
- **[Configuration Guide](CONFIGURATION.md)** - Detailed configuration options
- **[Performance Tuning](PERFORMANCE.md)** - Optimization guidelines
- **[Runbook](docs/runbook/README.md)** - Common issues and solutions

---

## 🤖 Development with AI

This project was developed with assistance from **GitHub Copilot**, which helped accelerate development while maintaining high standards for code quality, testing, and documentation.

---

## 📄 License

This project is licensed under the MIT License - see the [LICENSE.md](LICENSE.md) file for details.

---

## 🙏 Acknowledgments

Based on [distributed-rate-limiter](https://github.com/uppnrise/distributed-rate-limiter) by Burhanettin Nacar.

- **Spring Boot Team** - For the excellent framework
- **Redis Labs** - For the high-performance data store
- **Testcontainers** - For making integration testing seamless
- **Open Source Community** - For inspiration and feedback

---

## 🆘 Support

- **Documentation**: Check the [docs/](docs/) directory for comprehensive guides
- **Issues**: Report bugs and request features via [GitHub Issues](https://github.com/m4milaad/sentinelflow/issues)
- **Examples**: See [docs/examples/](docs/examples/) for integration examples

---

<div align="center">

**Built with ❤️ for the developer community**

[⭐ Star this project](https://github.com/m4milaad/sentinelflow) if you find it useful!

</div>
