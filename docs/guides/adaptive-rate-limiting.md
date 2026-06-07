# Adaptive limits

SentinelFlow can change limits by itself: down when one of your services is overloaded or a key suddenly gets far more traffic than usual, up when a service says it has room. It follows fixed rules, there is no trained model.

It is off by default. Setting a limit by hand, at the end of this page, always works.

## Turn it on

```properties
ratelimiter.adaptive.enabled=true
```

From now on, unusual traffic lowers limits. To make limits follow the load of your services, let the services report it.

## Let your services report their health

SentinelFlow answers before a request is made and never sees how it went. So your services tell it, about every 15 seconds:

```bash
curl -X POST http://localhost:8080/api/ratelimit/adaptive/health \
  -H "X-Api-Key: $API_KEY" -H "Content-Type: application/json" \
  -d '{"keys": "shop:*", "instance": "shop-1", "cpuUtilization": 0.85, "errorRate": 0.01, "responseTimeP95Ms": 420}'
```

- `keys` are the rate limit keys whose requests end up at this service. The API key must be allowed to use them.
- Send at least one of the three values. `cpuUtilization` and `errorRate` go from 0 to 1.
- Give each instance its own `instance`. The worst one counts.
- A report counts for one minute. Limits follow within 5 seconds.

The [client libraries](../../clients/README.md) have a method for it. The Adaptive page of the dashboard shows who reports what.

## The rules

The first line that fits decides.

| What is known | Limit | Sure |
|---|---|---|
| The service is overloaded: CPU over 80%, more than 5% failed, or the slowest 5% take over 2 seconds | 30% lower | 85% |
| Traffic is 6 or more deviations above usual | 40% lower | 90% |
| Traffic is 4 to 6 deviations above usual | 20% lower | 75% |
| Traffic is 3 to 4 deviations above usual | as configured | |
| The service has room: CPU under 30%, less than 0.1% failed, and the slowest 5% within 500 ms if reported | 30% higher | 75% |
| The service has some room: CPU under 50% and less than 0.5% failed | 10% higher | 65% |

Changes always start from the configured limit, so they do not add up, and they end when their reason ends. Without a report, limits are never raised.

### What "usual" means

For each key, the server compares the last 10 seconds that had traffic with the up to 1,000 such seconds before them. It needs 100 of them first. Until then the key is shown as `LEARNING`, and only health reports change its limit. Less traffic than usual changes nothing. Each instance learns from the traffic it sees, and forgets a key after an hour without requests.

[Abuse blocking](configuration.md) uses the same numbers, but only acts on at least three times the usual traffic.

## Settings

| Setting | Default | Meaning |
|---|---|---|
| `ratelimiter.adaptive.enabled` | `false` | Automatic changes |
| `ratelimiter.adaptive.evaluation-interval-ms` | `300000` | How often traffic is judged. Health reports work at once |
| `ratelimiter.adaptive.min-confidence-threshold` | `0.7` | Rules that are less sure are not used. With `0.65`, some room is enough for 10% more |
| `ratelimiter.adaptive.max-adjustment-factor` | `2.0` | At most this many times the configured limit, at least one divided by it |
| `ratelimiter.adaptive.min-capacity` | `10` | Never lowered below this. Limits that are smaller anyway stay |
| `ratelimiter.adaptive.max-capacity` | `100000` | Never raised above this |

## See what happens

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/ratelimit/adaptive/shop:42/status
```

```json
{
  "key": "shop:42",
  "currentLimits": {"capacity": 70, "refillRate": 7},
  "adaptiveStatus": {
    "mode": "ADAPTIVE",
    "confidence": 0.85,
    "recommendedLimits": {"capacity": 70, "refillRate": 7},
    "reasoning": {
      "decision": "The service reports that it is overloaded",
      "systemMetrics": "CPU 95%, 1.0% failed, 95% answered within 420 ms",
      "traffic": "3.2 tokens per second, usually 2.9"
    }
  },
  "timestamp": "2027-01-02T12:00:00Z"
}
```

`mode` is `STATIC` (as configured), `LEARNING`, `ADAPTIVE` or `OVERRIDE` (set by hand). The answer to a check has an `adaptiveInfo` with the old and new limit while a limit is changed.

## Set a limit by hand

For a planned campaign, or to take a key out of the automatic changes. It comes before every other limit, is saved in Redis, and stays until you remove it:

```bash
curl -X POST http://localhost:8080/api/ratelimit/adaptive/shop:42/override \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"capacity": 5000, "refillRate": 500, "reason": "Newsletter on Friday"}'

curl -X DELETE -H "Authorization: Bearer $TOKEN" \
  http://localhost:8080/api/ratelimit/adaptive/shop:42/override
```

For a limit that should end by itself, use a schedule.

## API

All paths start with `/api/ratelimit/adaptive`.

| Call | What it does |
|---|---|
| `POST /health`, `GET /health` | Report the health of a service, and list the reports of the last minute |
| `GET /{key}/status` | The limit of a key and why |
| `POST /{key}/override`, `DELETE /{key}/override` | Set a limit by hand, and remove it |
| `GET /overrides` | The keys with a limit set by hand |
| `GET /config` | The settings |

## If a limit does not change

- `enabled` in `/config` must be `true`.
- `LEARNING` in the status: the key has not had 100 seconds with traffic yet.
- `GET /health` must list your service, and its `keys` must match the key.
- The key must have been used in the last hour, on the instance you ask.
