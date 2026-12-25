# Leaky Bucket Algorithm Examples

The Leaky Bucket algorithm enforces constant output rates through request queuing, making it ideal for traffic shaping and downstream system protection.

> `/api/ratelimit/check` answers at once: a leaky bucket accepts requests until it is full and drains at `refillRate`
> per second. It does not hold requests back. `$TOKEN` is an admin token, see [curl examples](curl-examples.md#authentication).

## Basic Usage

### API Gateway Traffic Shaping

```bash
# Configure leaky bucket for API gateway
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/patterns/gateway:* \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 50,
    "refillRate": 10,
    "algorithm": "LEAKY_BUCKET"
  }'

# Process exactly 10 requests per second, queue up to 50 requests
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "gateway:service_a",
    "apiKey": "your-api-key",
    "tokens": 1
  }'
```

### Database Connection Pool Protection

```bash
# Ensure database receives exactly 5 queries per second
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/db:connection_pool \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 20,
    "refillRate": 5,
    "algorithm": "LEAKY_BUCKET"
  }'

curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "db:connection_pool",
    "apiKey": "your-api-key",
    "tokens": 1
  }'
```

## Configuration Examples

### application.properties

```properties
# Default leaky bucket configuration
ratelimiter.algorithm=LEAKY_BUCKET
ratelimiter.capacity=10
ratelimiter.refillRate=2

# Traffic shaping for downstream services
ratelimiter.patterns.[downstream\:*].algorithm=LEAKY_BUCKET
ratelimiter.patterns.[downstream\:*].capacity=50
ratelimiter.patterns.[downstream\:*].refillRate=10

# Database protection
ratelimiter.patterns.[db\:*].algorithm=LEAKY_BUCKET
ratelimiter.patterns.[db\:*].capacity=20
ratelimiter.patterns.[db\:*].refillRate=5

# Message queue rate limiting
ratelimiter.patterns.[queue\:*].algorithm=LEAKY_BUCKET
ratelimiter.patterns.[queue\:*].capacity=100
ratelimiter.patterns.[queue\:*].refillRate=25
```

## Use Cases

### 1. Microservice Rate Limiting

Protect downstream microservices with consistent request rates:

```bash
# Service A can handle 15 requests/second
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/service:payment \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 30,
    "refillRate": 15,
    "algorithm": "LEAKY_BUCKET"
  }'

# Test the rate limiting
for i in {1..20}; do
  curl -X POST http://localhost:8080/api/ratelimit/check \
    -H "Content-Type: application/json" \
    -d "{\"key\": \"service:payment\", \"tokens\": 1, \"apiKey\": \"$API_KEY\"}" &
done
```

### 2. SLA Compliance

Ensure consistent processing rates for service agreements:

```bash
# Premium tier: 100 requests/second, 200 queue capacity
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/tier:premium \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 200,
    "refillRate": 100,
    "algorithm": "LEAKY_BUCKET"
  }'

# Standard tier: 25 requests/second, 50 queue capacity
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/tier:standard \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 50,
    "refillRate": 25,
    "algorithm": "LEAKY_BUCKET"
  }'
```

## Comparison with Other Algorithms

### Traffic Patterns

```bash
# Token Bucket - allows bursts
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/burst:allowed \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 10,
    "refillRate": 2,
    "algorithm": "TOKEN_BUCKET"
  }'

# Leaky Bucket - constant rate, no bursts
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/burst:prevented \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 10,
    "refillRate": 2,
    "algorithm": "LEAKY_BUCKET"
  }'

# Send 10 requests rapidly to both
for algorithm in "burst:allowed" "burst:prevented"; do
  echo "Testing $algorithm:"
  for i in {1..10}; do
    response=$(curl -s -X POST http://localhost:8080/api/ratelimit/check \
      -H "Content-Type: application/json" \
      -d "{\"key\": \"$algorithm\", \"tokens\": 1, \"apiKey\": \"$API_KEY\"}")
    echo "Request $i: $response"
  done
  echo ""
done
```

## Monitoring and Metrics

### Check the Configuration

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/admin/limits/gateway:service_a
```

### Performance Metrics

```bash
curl -s http://localhost:8080/actuator/prometheus | grep sentinel_
```

## Redis Distributed Mode

When running with Redis, the level of a leaky bucket is shared across instances:

```bash
# Redis is on by default
java -jar target/sentinelflow-1.4.0.jar --spring.data.redis.host=your-redis-server

# All instances share the same level
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{
    "key": "shared:queue",
    "apiKey": "your-api-key",
    "tokens": 1
  }'
```

## Best Practices

### 1. Queue Sizing

- **Small queues** (capacity < 10): Low latency, frequent rejections
- **Medium queues** (capacity 10-100): Balanced throughput and latency
- **Large queues** (capacity > 100): High throughput, higher latency

### 2. Rate Selection

- **Conservative rates**: Ensure downstream systems can handle the load
- **Monitor processing**: Watch for queue buildup indicating backpressure
- **Adjust based on SLAs**: Match leak rate to service level requirements

### 3. Error Handling

```java
try {
    boolean allowed = rateLimiterService.isAllowed("service:critical", 1);
    if (!allowed) {
        // Handle rate limit gracefully
        return ResponseEntity.status(429)
            .header("Retry-After", "1")
            .body("Rate limit exceeded");
    }
    // Process request
} catch (Exception e) {
    // Handle service errors
    logger.warn("Rate limiter error, allowing request", e);
    // Fail open for availability
}
```

### 4. Configuration Management

```bash
# Monitor configuration effectiveness
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/admin/keys

# Adjust capacity based on observed patterns
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/service:payment \
  -H "Content-Type: application/json" \
  -d '{
    "capacity": 60,
    "refillRate": 20,
    "algorithm": "LEAKY_BUCKET"
  }'
```

## Troubleshooting

### Many Rejected Requests

```bash
# Allowed and denied requests per key
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/metrics

# If a bucket is full all the time:
# 1. Increase the leak rate (if downstream can handle it)
# 2. Increase the capacity (for burst tolerance)
# 3. Scale downstream services
```
