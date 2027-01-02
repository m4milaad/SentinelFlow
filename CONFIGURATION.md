# Configuration Management

The sentinelflow supports flexible configuration management with per-key overrides, pattern-based configurations, and dynamic reloading.

## Configuration Hierarchy

Configuration is resolved in the following order of precedence:

1. **Exact key match** - Specific configuration for an exact key
2. **Pattern match** - Configuration for keys matching a pattern (the longest matching pattern wins)
3. **Default configuration** - Fallback configuration for all other keys

## Configuration Options

### Application Properties

Configure default limits in `application.properties`:

```properties
# Default limits (applied to all keys unless overridden)
ratelimiter.capacity=10
ratelimiter.refillRate=2
ratelimiter.cleanupIntervalMs=60000
ratelimiter.algorithm=TOKEN_BUCKET

# Per-key overrides (exact key matching)
ratelimiter.keys.premium_user.capacity=50
ratelimiter.keys.premium_user.refillRate=10
ratelimiter.keys.premium_user.algorithm=TOKEN_BUCKET

# Pattern-based configurations (supports * wildcard).
# The brackets keep the special characters, and ":" must be written as "\:" in a .properties file.
ratelimiter.patterns.[user\:*].capacity=20
ratelimiter.patterns.[user\:*].refillRate=5
ratelimiter.patterns.[user\:*].algorithm=TOKEN_BUCKET

ratelimiter.patterns.[api\:*].capacity=100
ratelimiter.patterns.[api\:*].refillRate=50
ratelimiter.patterns.[api\:*].algorithm=SLIDING_WINDOW

ratelimiter.patterns.[batch\:*].capacity=1000
ratelimiter.patterns.[batch\:*].refillRate=100
ratelimiter.patterns.[batch\:*].algorithm=FIXED_WINDOW

# Traffic shaping with Leaky Bucket
ratelimiter.patterns.[traffic\:*].capacity=50
ratelimiter.patterns.[traffic\:*].refillRate=10
ratelimiter.patterns.[traffic\:*].algorithm=LEAKY_BUCKET

# Composite rate limiting (set algorithm to COMPOSITE and use API for detailed config)
ratelimiter.patterns.[enterprise\:*].algorithm=COMPOSITE
ratelimiter.patterns.[enterprise\:*].capacity=10000
ratelimiter.patterns.[enterprise\:*].refillRate=1000

ratelimiter.patterns.[*\:admin].capacity=1000
ratelimiter.patterns.[*\:admin].refillRate=500

# CORS configuration
ratelimiter.cors.allowed-origins=https://app.example.com,https://admin.example.com
ratelimiter.cors.allowed-origin-patterns=https://*.internal.example.com
ratelimiter.cors.allowed-methods=GET,POST,PUT,DELETE,OPTIONS,PATCH
ratelimiter.cors.allowed-headers=Authorization,Content-Type,X-Requested-With,Accept,Origin,Access-Control-Request-Method,Access-Control-Request-Headers,X-Api-Key
ratelimiter.cors.exposed-headers=X-Correlation-ID,X-Trace-ID,X-Span-ID,X-RateLimit-Limit,X-RateLimit-Remaining,X-RateLimit-Reset,Retry-After
ratelimiter.cors.allow-credentials=true
ratelimiter.cors.max-age=3600
```

### Trying a Limit Without Refusing Anything

`testMode` counts what a limit would refuse, but lets everything through. It works for keys, patterns and the default:

```properties
ratelimiter.patterns.[user\:*].testMode=true
```

### When Redis Fails

`ratelimiter.redis.on-failure` (or `RATELIMITER_REDIS_ON_FAILURE`) says what checks answer until Redis is back:

| Value | Effect |
|---|---|
| `LOCAL` (default) | Each instance counts in its own memory. With 3 instances a caller can get up to 3 times the limit |
| `ALLOW` | Everything is allowed |
| `BLOCK` | Everything is refused with `429` |

### Allowed Addresses

`ratelimiter.security.ip.whitelist` and `blacklist` (comma-separated) take addresses and ranges such as `10.0.0.0/8` or `2001:db8::/32`. They apply to the checks. Outside the `production` profile the whitelist is `127.0.0.1,::1`, so set it (empty for every address) when callers run on other machines.

### Change Log

`ratelimiter.change-log.max-entries` (default 2000) is how many changes by admins are kept for `/admin/changes` and the dashboard. Each is also written to the log.

### Alerts

Alerts are added on the Alerts page of the dashboard or with `POST /api/alerts`, up to 20. The server checks every 30 seconds and sends a message when

- a key was rejected as often as you chose within 5 minutes, at most once an hour for each key,
- an API key expires within a week, and again on its last day,
- an instance cannot reach Redis, and when it is back. Each instance tells on its own.

Slack and Discord get a message for the channel. Every other address gets a `POST` with `{"text": "...", "event": "limit-reached", "at": "2027-01-02T08:00:00Z"}`; the other events are `api-key-expires`, `redis-lost`, `redis-connected` and `test`.

The server only sends to `https://` addresses on the internet, never to private ones, so that nobody with a login can use it to reach servers behind your firewall. If the receiver is inside your own network, set `ratelimiter.alerts.allow-private-addresses=true`, which also allows `http://`. An alert that does not arrive is tried again after 5 minutes, except those about Redis.

Keys beyond the 500 first ones of each hour are counted together in the history, so there are no alerts about them.

### Access Log

`ratelimiter.access-log.max-entries` (or `ACCESS_LOG_MAX_ENTRIES`, default 10000) is how many of the latest checks are kept, each with key, API key and caller address. `0` turns the log off.

### CORS Configuration

All HTTP endpoints now use a single global CORS policy backed by `ratelimiter.cors.*` properties.

- `ratelimiter.cors.allowed-origins` sets explicit origins.
- `ratelimiter.cors.allowed-origin-patterns` supports wildcard-style host patterns.
- `ratelimiter.cors.allow-credentials` controls credentialed cross-origin requests.
- Spring environment binding also supports environment variables such as `RATELIMITER_CORS_ALLOWED_ORIGINS`.

### Pattern Matching

Patterns support the `*` wildcard character:

- `user:*` matches `user:123`, `user:abc`, etc.
- `*:admin` matches `user:admin`, `system:admin`, etc.
- `api:v1:*` matches `api:v1:users`, `api:v1:orders`, etc.
- `*` matches any key

## Dynamic Configuration API

These calls need an admin token, see [API.md](docs/API.md#admin-authentication). Changes are saved
in Redis: they survive a restart and reach every other instance within 5 seconds. They apply to the next request; tokens
already used stay used.

- A saved limit wins over `application.properties`, also when you edit the file later.
- Removing a limit that comes from `application.properties` keeps it removed. To use the file again, delete the Redis keys
  `sentinel:limits:default`, `sentinel:limits:keys` and `sentinel:limits:patterns`; every instance follows within 5 seconds.
- While Redis is down, the known limits stay in force and changes are refused with `503`. An instance that starts without
  Redis uses `application.properties` until Redis is back.
- With `ratelimiter.redis.enabled=false`, changes stay in memory and are lost on restart.

Schedules (`sentinel:schedules`), geographic rules (`sentinel:geographic:rules`) and adaptive overrides (`sentinel:adaptive:overrides`) work the same way.

### Get Current Configuration

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/ratelimit/config
```

### Update Per-Key Configuration

```bash
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/premium_user \
  -H "Content-Type: application/json" \
  -d '{"capacity": 50, "refillRate": 10, "cleanupIntervalMs": 30000}'
```

### Update Pattern Configuration

```bash
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/patterns/api:* \
  -H "Content-Type: application/json" \
  -d '{"capacity": 100, "refillRate": 50}'
```

### Update Default Configuration

```bash
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/default \
  -H "Content-Type: application/json" \
  -d '{"capacity": 20, "refillRate": 5}'
```

### Remove Configurations

```bash
# Remove per-key configuration
curl -H "Authorization: Bearer $TOKEN" -X DELETE http://localhost:8080/api/ratelimit/config/keys/premium_user

# Remove pattern configuration
curl -H "Authorization: Bearer $TOKEN" -X DELETE http://localhost:8080/api/ratelimit/config/patterns/api:*
```

### Reload Configuration

Clear all caches and reset all counters:

```bash
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/reload
```

### Configuration Statistics

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/ratelimit/config/stats
```

Returns:
```json
{
  "cacheSize": 5,
  "bucketCount": 3,
  "keyConfigCount": 2,
  "patternConfigCount": 1
}
```

## Examples

### Basic Rate Limiting

```bash
# Check rate limit for a user (uses default configuration)
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key": "user:123", "apiKey": "your-api-key", "tokens": 1}'
```

### Pattern-Based Configuration

After setting up pattern `user:*` with capacity 20:

```bash
# Both requests use the same pattern configuration
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key": "user:alice", "apiKey": "your-api-key", "tokens": 1}'

curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key": "user:bob", "apiKey": "your-api-key", "tokens": 1}'
```

### Per-Key Override

```bash
# Set specific configuration for a VIP user
curl -H "Authorization: Bearer $TOKEN" -X POST http://localhost:8080/api/ratelimit/config/keys/user:vip \
  -H "Content-Type: application/json" \
  -d '{"capacity": 1000, "refillRate": 100}'

# This user gets the VIP configuration, not the pattern
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key": "user:vip", "apiKey": "your-api-key", "tokens": 50}'
```

## Algorithm Configuration

### Available Algorithms

The rate limiter supports these algorithms, each optimized for different scenarios:

#### TOKEN_BUCKET (Default)
- **Best for**: General API rate limiting with burst handling
- **Memory**: ~8KB per active key
- **Behavior**: Allows bursts up to capacity, smooth refill over time

#### SLIDING_WINDOW  
- **Best for**: Strict rate enforcement with precise timing
- **Memory**: ~8KB per active key
- **Behavior**: Tracks requests within sliding time window

#### FIXED_WINDOW
- **Best for**: Memory-efficient rate limiting with predictable resets
- **Memory**: ~4KB per active key (50% less than other algorithms)
- **Behavior**: Counter resets at fixed intervals, clear boundaries

#### LEAKY_BUCKET
- **Best for**: Traffic shaping and consistent output rates
- **Memory**: ~16KB per active key (due to queue storage)
- **Behavior**: Queue-based processing at constant rate, regardless of input bursts

### Algorithm Selection Examples

```properties
# High-throughput APIs - use Fixed Window for memory efficiency
ratelimiter.patterns.[api\:high-volume\:*].algorithm=FIXED_WINDOW
ratelimiter.patterns.[api\:high-volume\:*].capacity=1000

# Critical APIs - use Sliding Window for precise control
ratelimiter.patterns.[api\:critical\:*].algorithm=SLIDING_WINDOW
ratelimiter.patterns.[api\:critical\:*].capacity=100

# User-facing APIs - use Token Bucket for good UX
ratelimiter.patterns.[user\:*].algorithm=TOKEN_BUCKET
ratelimiter.patterns.[user\:*].capacity=50

# Traffic shaping - use Leaky Bucket for consistent output
ratelimiter.patterns.[gateway\:*].algorithm=LEAKY_BUCKET
ratelimiter.patterns.[gateway\:*].capacity=100
ratelimiter.patterns.[gateway\:*].refillRate=20
```

## Notes

- Configuration changes apply to the next request
- The reload endpoint clears all counters, so every key starts with its full limit again
- Partial configuration is supported (e.g., only setting capacity will use defaults for other values)
