# Performance

## Measured

`tools/benchmark/run.sh` starts an image with Redis on its own CPUs, warms it up and sends checks as fast as it answers. It
needs only Docker and 10 CPU threads.

```bash
docker build -f apps/server/Dockerfile -t sentinelflow:local .
sh tools/benchmark/run.sh sentinelflow:local        # 64 connections, 20 seconds per line
sh tools/benchmark/run.sh sentinelflow:local 8 30   # 8 connections, 30 seconds
```

On 27 December 2026, on a laptop with an Intel i7-13650HX and Docker Desktop, with 4 CPU threads for SentinelFlow, 2 for
Redis and 4 for the load generator:

| Version | Connections | Keys | Allowed | Requests/s | p50 | p95 | p99 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 2.0 | 64 | 1 | 0 % | 20,350 | 2.7 ms | 9.8 ms | 14.9 ms |
| 2.0 | 64 | 1,000 | 100 % | 19,568 | 2.8 ms | 10.2 ms | 18.5 ms |
| 2.0 | 64 | 100,000 | 100 % | 20,224 | 2.8 ms | 8.9 ms | 16.4 ms |
| 2.0 | 8 | 1 | 0 % | 11,269 | 0.6 ms | 1.7 ms | 6.0 ms |
| 2.0 | 8 | 1,000 | 100 % | 7,435 | 0.9 ms | 4.2 ms | 16.7 ms |
| 2.0 | 8 | 100,000 | 100 % | 7,224 | 1.0 ms | 2.5 ms | 8.5 ms |
| before 2.0 | 64 | 1 | 0 % | 4,402 | 14.7 ms | 39.3 ms | 54.4 ms |
| before 2.0 | 64 | 1,000 | 100 % | 5,685 | 10.7 ms | 30.6 ms | 41.9 ms |
| before 2.0 | 64 | 100,000 | 100 % | 5,252 | 13.2 ms | 36.4 ms | 51.4 ms |

An earlier run of 2.0 on the same laptop reached 14,000 to 15,000. Compare only numbers from the same machine and hour.

The image used up to 720 MB of its 1 GB. A key with a token bucket takes about 130 bytes in Redis, for 24 hours after its last use.

Not measured: several instances, a Redis on another machine (each check waits for one round trip), a Redis Cluster under load.

## What limits the speed

The CPU of SentinelFlow, not Redis. Of a check's time, about a quarter is the rate limiter itself including Redis, the rest is HTTP, JSON and
the framework. So:

- **More speed**: more CPU, or more instances behind a load balancer. They share the counters through Redis.
- **Lower latency**: Redis close to SentinelFlow, and fewer requests at once per instance.
- **Fewer checks**: ask once for several tokens (`"tokens": 10`) where a caller does things in batches.
- **Logging**: `DEBUG` for `io.sentinelflow` writes several lines per check and costs a lot.

## Settings

```properties
# Connections to Redis. More only helps when requests wait for one
spring.data.redis.lettuce.pool.max-active=20
# How long a check waits for Redis before the instance answers by itself
spring.data.redis.timeout=2s
# How often counters in memory that nobody uses are removed
ratelimiter.cleanupIntervalMs=60000
```

The algorithm hardly matters for the speed: each check is one call of the same script in Redis. Choose it by
[how it should behave](choosing-a-limit.md).

Redis needs persistence and the eviction policy `volatile-lru`, see the [deployment guide](../deployment/README.md).

## Watching it

`GET /actuator/prometheus` has the response times (`http_server_requests_seconds`) and `sentinel_redis_connected`. The
[Grafana dashboard](../../deploy/monitoring/grafana) shows both.

The dashboard's load test, `/api/benchmark/run` and the [Gatling tests](load-testing.md) also produce load. They run on the
same machine as the server, so they are for comparing two versions, not for finding the highest speed.
