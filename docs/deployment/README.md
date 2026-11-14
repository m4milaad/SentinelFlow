# Running SentinelFlow

You need the server and a Redis. The dashboard is inside the server.

| | Good for |
|---|---|
| [Docker Compose](#docker-compose) | One machine |
| [The image or the JAR](#the-image-or-the-jar) | Your own way of running things |
| [Kubernetes](../../deploy/kubernetes/README.md) | Several instances |

Then go through [before real traffic](#before-real-traffic).

## Docker Compose

```bash
cd deploy/compose
cp .env.example .env     # set API_KEYS and ADMIN_PASSWORD
docker compose up -d
```

This builds the image, and starts it with a Redis that keeps its data in the volume `sentinelflow_redis-data`. Open `http://localhost:8080` and sign in with `admin`. `docker compose logs -f app` shows the log, and `docker compose down` stops both and keeps the data.

Prometheus on port 9090 and Grafana on port 3001 come with a second file, after you set `GRAFANA_PASSWORD` in `.env`:

```bash
docker compose -f docker-compose.yml -f docker-compose.observability.yml up -d
```

To work on the server, start only Redis with `docker compose up -d redis` and run the server from `apps/server`.

## The image or the JAR

`ghcr.io/m4milaad/sentinelflow` is for amd64 and arm64. `:2.1` is always the latest fix of 2.1. The JAR of each [release](https://github.com/m4milaad/SentinelFlow/releases) needs Java 25.

```bash
docker run -d -p 8080:8080 --env-file sentinelflow.env ghcr.io/m4milaad/sentinelflow:2.1
```

```
SPRING_PROFILES_ACTIVE=production
SPRING_DATA_REDIS_HOST=redis.internal
API_KEYS=...
ADMIN_PASSWORD=...
ADMIN_JWT_SIGNING_KEY=...
```

The image runs as a user without rights, and its health check asks `/actuator/health/readiness`. Set the memory of Java with `JAVA_OPTS`, for example `-Xmx640m` in a container with 1 GB. On `SIGTERM` the server finishes what it is doing, for at most 30 seconds.

To build it yourself: `docker build -f apps/server/Dockerfile -t sentinelflow .` in the top folder.

## Before real traffic

- [ ] **Profile `production`.** It does not start with missing secrets.
- [ ] **The same `ADMIN_JWT_SIGNING_KEY` everywhere.** Otherwise people are signed out whenever another instance answers.
- [ ] **One API key per service**, restricted to its own rate limit keys. See the [recipe](../examples/README.md#one-api-key-per-team-each-only-for-its-own-limits).
- [ ] **TLS in front of it**, from your proxy or ingress. API keys and passwords are in the requests.
- [ ] **`server.forward-headers-strategy=native`** behind a proxy, and no way around the proxy. Otherwise country rules, allowed addresses and the access log only see the proxy.
- [ ] **`/actuator/prometheus` and the dashboard not on the internet**, if you can avoid it. Services only need `/api/ratelimit`.
- [ ] **Redis that keeps its data.** See below.
- [ ] **A decision about outages**, on [both sides](#when-something-breaks).
- [ ] **An [alert](../guides/configuration.md#alerts)** to your team, tested once with its button.

### Redis

Limits, API keys and history are only there. So:

```
appendonly yes
maxmemory 512mb
maxmemory-policy volatile-lru
```

`volatile-lru` only deletes counters, which expire anyway. `allkeys-lru` could delete your API keys. Redis 7 and 8 are tested.

Only SentinelFlow should reach Redis, with a password. Put it close by, because each check waits for one answer.

On a Redis Cluster, set `spring.data.redis.cluster.nodes=redis1:6379,redis2:6379,redis3:6379`. This is tested with three nodes. Give each node a replica: when one fails, every instance treats Redis as away until the cluster works again. Limits that are [shared by several keys](../guides/choosing-a-limit.md#several-limits-for-one-request) are all on one node.

### Several instances

Put any load balancer in front. Instances do not know each other and need no fixed assignment of callers. They share counters at once, and changed settings within 5 seconds. Only these things are of one instance: `/metrics`, `GET /admin/keys`, and what [adaptive limits](../guides/adaptive-rate-limiting.md) learn about usual traffic.

[How fast it is](../guides/performance.md), and how much an instance can take.

## When something breaks

Two decisions say what happens to your callers:

| What is away | Who decides | Default |
|---|---|---|
| Redis | [`ratelimiter.redis.on-failure`](../guides/configuration.md#when-redis-is-away) in the server | Each instance counts alone |
| SentinelFlow | [`on-failure`](../../clients/README.md) in the client or the gateway | Requests pass |

What to do then is in the [runbook](../runbook/README.md).

## Updating

Read the [changelog](../../CHANGELOG.md), then replace the image. Saved data is taken over. Go back by starting the old version again.
