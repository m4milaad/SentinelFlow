# Runbook

For whoever is on call. The names are those of the [Kubernetes files](../../deploy/kubernetes/README.md), and the alerts those in `deploy/kubernetes/monitoring/prometheus/rules.yaml`.

## First

```bash
kubectl -n rate-limiter get pods
kubectl -n rate-limiter logs -l app.kubernetes.io/name=sentinelflow --tail=50 | grep -E 'ERROR|Redis'
```

Then ask: **are callers refused who should not be?** If so, let requests through first and look for the reason afterwards. Put the default and the limit in question into [test mode](../guides/choosing-a-limit.md#try-it-on-real-traffic-first) in the dashboard. It works within 5 seconds and nobody is refused any more.

Was something changed? The Changes page of the dashboard, or `GET /admin/changes`, shows who changed which limit and when.

## Rate limiter down

No instance answers. The [clients](../../clients/README.md) let requests through unless you told them to block, so your services should still work.

```bash
kubectl -n rate-limiter describe pod -l app.kubernetes.io/name=sentinelflow | tail -20
kubectl -n rate-limiter logs -l app.kubernetes.io/name=sentinelflow --previous --tail=50
```

| You see | Then |
|---|---|
| `Could not resolve placeholder 'API_KEYS'`, or `ADMIN_PASSWORD`, or `ADMIN_JWT_SIGNING_KEY` | It is missing in `secrets.env`. Deploy again |
| `OOMKilled` | More memory for the container, and `-Xmx` at about two thirds of it |
| `ImagePullBackOff` | The tag in `environments/prod/kustomization.yaml` does not exist |
| It began with a new version | `kubectl -n rate-limiter rollout undo deployment/rate-limiter` |

## Redis down

Also for `RateLimiterWithoutRedis`. Checks are still answered, by [`ratelimiter.redis.on-failure`](../guides/configuration.md#when-redis-is-away). Settings cannot be changed until it is back.

```bash
kubectl -n rate-limiter get pods,pvc -l app.kubernetes.io/name=redis
kubectl -n rate-limiter logs deployment/redis -c redis --tail=50
kubectl -n rate-limiter exec deployment/redis -c redis -- redis-cli ping
```

- **`PONG`, but the server does not reach it:** the password in `secrets.env` was changed for one of them only, or a network policy is in the way.
- **The pod does not start:** look at its volume. If the disk is full, make it larger.
- **The data is broken:** [restore a backup](#restoring).

The server connects again by itself. Do not restart it: with `LOCAL`, each instance would forget what it counted.

## Redis high memory

With `volatile-lru`, Redis now deletes counters that were not used for the longest time. These callers start with a full limit, nothing else happens.

```bash
kubectl -n rate-limiter exec deployment/redis -c redis -- redis-cli info memory | grep -E 'used_memory_human|maxmemory_human'
kubectl -n rate-limiter exec deployment/redis -c redis -- redis-cli --bigkeys
```

If there are far more keys than callers, something in the key changes with each request, such as a session or a time. Fix it there. Otherwise raise `--maxmemory` in `base/redis.yaml` and the memory of the container with it.

**Never use `FLUSHDB` or `FLUSHALL`.** Limits, API keys and history would be gone too. To start all counters again, use `POST /api/ratelimit/config/reload`.

## High latency

Half of the answers usually take under 5 ms. Find out which side is slow:

```bash
kubectl -n rate-limiter top pods
kubectl -n rate-limiter exec deployment/redis -c redis -- redis-cli --latency
```

| You see | Then |
|---|---|
| The server is at its CPU limit | More instances: raise `minReplicas` in `hpa.yaml` |
| Redis needs over 1 ms | It is far away, or busy with something else. `redis-cli slowlog get 10` |
| `DEBUG` in the log | Turn it off, it costs a lot |
| Nothing is busy | The way from the caller, for example the ingress |

## High error rate

More than one of ten answers is a `5xx`. A refused request is `429` and does not count.

```bash
kubectl -n rate-limiter logs -l app.kubernetes.io/name=sentinelflow --tail=500 | grep ERROR
```

`503` means that settings were to be changed while [Redis is down](#redis-down). Anything else has a stack trace in the log. Each answer has an `X-Correlation-ID`, and the log lines of this request have the same.

## High CPU

Each check costs CPU, also a refused one. Look at the requests per second on the dashboard. More than usual: see [suspicious activity](#suspicious-activity). As usual: compare with the [measured speed](../guides/performance.md), and add instances.

## High memory

It grows with the number of different keys of the last hour. `Too many rate limit keys` in the log means that an instance had 1,000,000 and forgot the longest unused ones. Many more keys than callers means that the keys are wrong, see [Redis high memory](#redis-high-memory). If it keeps growing with the same number of keys, save a heap dump before you restart, and open an issue.

## High violations

Over 100 refusals per second. That is the job of a limiter, so first look who it is:

- Dashboard, first page: **Busiest keys** and **Keys over their limit**.
- `GET /admin/access-log?status=429&limit=100`: address and API key.

One of your own services in a loop: tell its team. Many normal callers: the limit is too low. Raise it, or put it into test mode while you think.

## Suspicious activity

Over 1,000 refusals per second.

1. Somebody is still getting through? Set an [emergency limit](../guides/schedules.md#right-now) for the pattern. It ends by itself.
2. It comes from a few addresses? Block them in the firewall or the ingress. That is cheaper than refusing them here.
3. It comes with one of your API keys? It has leaked. Turn it off on the Keys page, and create a new one.
4. Think about [abuse blocking](../guides/configuration.md#abuse-blocking) for the next time.

## Regular work

### Backup

```bash
BACKUP_DIR=./backups ./tools/backup/redis-backup.sh                       # of the namespace rate-limiter
S3_BUCKET=my-bucket BACKUP_DIR=./backups ./tools/backup/redis-backup.sh   # and a copy in S3
```

It deletes its own backups after 30 days, or after `RETENTION_DAYS`.

### Restoring

Replaces everything in Redis with the backup, so limits and API keys from after it are gone. It asks before it starts.

```bash
./tools/backup/redis-recovery.sh -f ./backups/redis_backup_20270102_030000.rdb -n rate-limiter
```

Afterwards open the dashboard and compare the limits with what you expect.

### A new version

```bash
./tools/deployment/deploy.sh prod IMAGE_TAG=2.1.0
kubectl -n rate-limiter rollout undo deployment/rate-limiter    # back
```

### Changing secrets

- **An API key:** create the new one in the dashboard, change the service, look on the Keys page until the old one is not used any more, delete it.
- **`ADMIN_JWT_SIGNING_KEY`:** change it and deploy. Everybody has to sign in again. Do this when somebody with access leaves.
