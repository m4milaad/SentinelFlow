# Client libraries

Small clients for Spring Boot, Node.js and Python. None of them brings another package into your project. Each is tested
against the real server in the pipeline. For other languages, see the [examples](../docs/examples/README.md).

They all behave the same way:

- **A refusal and an outage are different things.** `checked` is `false` when SentinelFlow did not answer in time, could
  not be reached or refused the API key. A warning is then logged at most every 10 seconds.
- **You decide what happens in an outage.** By default calls are allowed, so that a problem with SentinelFlow does not stop
  your service. Choose "block" where too many calls would be worse than none.
- **A call is never held up for long.** The default is half a second.

The files are attached to each [release](https://github.com/m4milaad/SentinelFlow/releases). They are not on Maven Central,
npm or PyPI.

## Spring Boot

For Spring Boot 3.5 and 4, Java 17 or later, with Spring MVC.

```bash
wget https://github.com/m4milaad/SentinelFlow/releases/download/v2.1.0/sentinelflow-spring-boot-starter-2.1.0.jar
mvn install:install-file -Dfile=sentinelflow-spring-boot-starter-2.1.0.jar
```

```xml
<dependency>
    <groupId>io.sentinelflow</groupId>
    <artifactId>sentinelflow-spring-boot-starter</artifactId>
    <version>2.1.0</version>
</dependency>
```

```properties
sentinelflow.url=http://localhost:8080
sentinelflow.api-key=your-api-key
# Optional, these are the defaults
sentinelflow.timeout=500ms
sentinelflow.on-failure=ALLOW
```

```java
@GetMapping("/search")
@RateLimited(key = "'search:' + #user")
public List<Result> search(@RequestParam String user) { ... }
```

Over the limit the method does not run and the caller gets `429` with `Retry-After`. The key is a Spring expression that
may use the parameters. For anything else, inject `SentinelFlowClient`:

```java
RateLimitResult result = sentinelFlow.check("report:" + customer, 5);
if (!result.allowed()) {
    return "Try again in " + result.retryAfter();
}
```

`SentinelFlowClient` needs only the JDK, so it also works without Spring.

## Node.js

For Node.js 20 or later. TypeScript types are included.

```bash
npm install https://github.com/m4milaad/SentinelFlow/releases/download/v2.1.0/sentinelflow-client-2.1.0.tgz
```

```js
import { SentinelFlow } from "sentinelflow-client";

const limiter = new SentinelFlow({ url: "http://localhost:8080", apiKey: process.env.SENTINELFLOW_API_KEY });

// Express: answers 429 over the limit
app.use("/api", limiter.middleware((req) => `user:${req.user.id}`));

// Or by hand
const { allowed, retryAfterSeconds } = await limiter.check(`report:${customer}`, 5);
```

Options: `timeoutMs` (500), `onFailure` (`"allow"` or `"block"`).

## Python

For Python 3.10 or later.

```bash
pip install https://github.com/m4milaad/SentinelFlow/releases/download/v2.1.0/sentinelflow_client-2.1.0-py3-none-any.whl
```

```python
from sentinelflow import SentinelFlow

limiter = SentinelFlow("http://localhost:8080", api_key="your-api-key")

result = limiter.check(f"user:{user_id}")
if not result.allowed:
    return "Too many requests", 429, {"Retry-After": str(result.retry_after_seconds or 1)}
```

In async code: `await limiter.check_async(...)`. Options: `timeout` in seconds (0.5), `on_failure` (`"allow"` or `"block"`).

## Reporting how your service is doing

With [adaptive limits](../docs/guides/adaptive-rate-limiting.md), SentinelFlow lowers the limits while your service is overloaded.
It only knows that if your service says so, about every 15 seconds:

```java
sentinelFlow.reportHealth("shop:*", "shop-1", cpu, errorRate, p95Ms);
```

```js
await limiter.reportHealth({ keys: "shop:*", instance: "shop-1", cpuUtilization: 0.4, errorRate: 0, responseTimeP95Ms: 120 });
```

```python
limiter.report_health("shop:*", "shop-1", cpu_utilization=0.4, error_rate=0, response_time_p95_ms=120)
```

## If every call says `checked: false`

The logged warning has the reason. `401` is a wrong API key. `403` is an API key that may not be used for this rate limit
key, or an address that is not allowed: outside the `production` profile, the server only answers its own machine until
you set `RATELIMITER_SECURITY_IP_WHITELIST` (empty for every address).
