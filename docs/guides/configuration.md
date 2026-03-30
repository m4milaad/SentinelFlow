# Settings

Settings go into `application.properties` next to the JAR, or into environment variables: `ratelimiter.redis.on-failure` is `RATELIMITER_REDIS_ON_FAILURE`. Limits, schedules, API keys and alerts are better changed in the dashboard or with the [API](api.md), without a restart.

## The first ones

| Variable | |
|---|---|
| `API_KEYS` | Comma-separated API keys for your services. More can be created in the dashboard. Without any, every check is refused |
| `ADMIN_USERNAME`, `ADMIN_PASSWORD` | The first account, `admin` if you set no name. Without a password, a random one is in the log of the start |
| `ADMIN_JWT_SIGNING_KEY` | Signs the sign-ins, at least 32 characters. The same on every instance |
| `SPRING_DATA_REDIS_HOST`, `_PORT`, `_PASSWORD` | Where Redis is. `localhost:6379` if not set |
| `SPRING_PROFILES_ACTIVE` | See below |

| Profile | |
|---|---|
| none | For your own computer. Only this computer may call the server |
| `docker` | Redis is at `redis`, and every address may call |
| `production` | Does not start without `API_KEYS`, `ADMIN_PASSWORD` and `ADMIN_JWT_SIGNING_KEY`. No API documentation. The log is JSON |

### More accounts

```properties
sentinel.security.admin.users[0].username=ops
sentinel.security.admin.users[0].password-hash=$2a$10$...
sentinel.security.admin.users[0].roles=OPERATOR
```

`password-hash` is BCrypt. The [roles](api.md#signing-in) are `VIEWER`, `OPERATOR` and `SUPER_ADMIN`.

## Limits

```properties
ratelimiter.capacity=10
ratelimiter.refillRate=2
ratelimiter.algorithm=TOKEN_BUCKET

ratelimiter.keys.reports.capacity=5
ratelimiter.keys.reports.refillRate=1

ratelimiter.patterns.[user\:*].capacity=100
ratelimiter.patterns.[user\:*].refillRate=10
ratelimiter.patterns.[user\:*].testMode=true

ratelimiter.patterns.[export\:*].capacity=20
ratelimiter.patterns.[export\:*].algorithm=FIXED_WINDOW
ratelimiter.patterns.[export\:*].windowSeconds=86400
```

Names with special characters need the brackets, and a `:` needs the `\`. [Choosing a limit](choosing-a-limit.md) explains the values. A limit without an `algorithm` takes the one of the default, and its `windowSeconds`.

`*` stands for any text, at any place: `user:*`, `*:admin`, `api:v1:*`. One exact key wins over patterns, and the longest pattern over the others.

**What was changed at runtime wins over this file**, also if you edit the file later, and a limit that was removed stays removed. To start from the file again, delete `sentinel:limits:default`, `sentinel:limits:keys` and `sentinel:limits:patterns` in Redis. Every instance follows within 5 seconds.

## When Redis is away

`ratelimiter.redis.on-failure` says what checks answer until it is back:

| | |
|---|---|
| `LOCAL` (default) | Each instance counts in its own memory. With three instances, a caller can get up to three times the limit |
| `ALLOW` | Everything passes |
| `BLOCK` | Everything is refused |

The known limits stay in force. Changes are refused with `503`. An instance that starts without Redis uses the file until Redis is back. A check waits for Redis for at most `spring.data.redis.timeout`, 2 seconds.

With `ratelimiter.redis.enabled=false` there is no Redis at all: each instance counts alone, and everything changed at runtime is gone after a restart.

## Who may call

| Setting | |
|---|---|
| `ratelimiter.security.ip.whitelist` | Addresses and ranges that may ask for checks: `10.0.0.0/8,2001:db8::/32`. Empty is everybody. Without a profile it is this computer only |
| `ratelimiter.security.ip.blacklist` | Those that may not |
| `server.forward-headers-strategy=native` | Take the address of the caller from `X-Forwarded-For`. Only when nobody can reach the server except through your proxy, because any caller can send this header |
| `ratelimiter.security.max-request-size` | 1MB |
| `ratelimiter.cors.allowed-origins` | Other websites whose pages may call the API: `https://app.example.com`. The built-in dashboard needs nothing |
| `ratelimiter.cors.allowed-origin-patterns` | The same with `*`: `https://*.example.com` |

## Abuse blocking

Blocks a key whose traffic jumps far above its usual, at least three times. Off by default, because a real rush can look the same.

```properties
sentinel.abuse-mitigation.enabled=true
sentinel.abuse-mitigation.policies[0].severity=CRITICAL
sentinel.abuse-mitigation.policies[0].action=TEMP_BLOCK
sentinel.abuse-mitigation.policies[0].block-duration=PT15M
```

`severity` is how unusual it is: `LOW`, `MEDIUM`, `HIGH` or `CRITICAL`, which start at 3, 4, 5 and 6 standard deviations. `action` is `TEMP_BLOCK` or `LOG_ONLY`. By default, critical blocks for 15 minutes, high for 5, and medium is only written to the log. The Blocked page of the dashboard shows who is blocked and can unblock.

## Alerts

Add them on the Alerts page or with [`POST /api/alerts`](api.md#alerts), up to 20. The server looks every 30 seconds and sends a message when

- a key was refused as often as you chose within 5 minutes, at most once per hour and key,
- an API key expires within a week, and again on its last day,
- an instance loses Redis, and when it is back. Each instance tells on its own.

Slack and Discord get a message for the channel. Any other address gets this as a `POST`:

```json
{"text": "...", "event": "limit-reached", "at": "2027-01-02T08:00:00Z"}
```

The other events are `api-key-expires`, `redis-lost`, `redis-connected` and `test`. An alert that does not arrive is tried again after 5 minutes, except those about Redis.

Only `https://` addresses on the internet are allowed, so that nobody with an account can reach servers behind your firewall this way. `ratelimiter.alerts.allow-private-addresses=true` allows your own network and `http://`.

Only the first 500 keys of each hour are counted one by one in the history. There are no alerts about the others.

## What is kept

| Setting | Default | |
|---|---|---|
| `ratelimiter.access-log.max-entries` or `ACCESS_LOG_MAX_ENTRIES` | 10000 | The latest checks, with the address of the caller. `0` keeps none |
| `ratelimiter.change-log.max-entries` | 2000 | Changes by people. Each is also in the log |

Traffic history is kept for 70 days, 30 load tests, 100 reports and 50 results per test name.

## Country rules and adaptive limits

Their settings are on their own pages: [country rules](geographic-rate-limiting.md), [adaptive limits](adaptive-rate-limiting.md#settings).
