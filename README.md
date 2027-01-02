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
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![CI/CD Pipeline](https://github.com/m4milaad/SentinelFlow/actions/workflows/ci-cd.yml/badge.svg?branch=main)](https://github.com/m4milaad/SentinelFlow/actions/workflows/ci-cd.yml)
[![Security: CodeQL and secret scan](https://github.com/m4milaad/SentinelFlow/actions/workflows/security.yml/badge.svg?branch=main)](https://github.com/m4milaad/SentinelFlow/actions/workflows/security.yml)
[![Backend coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fm4milaad%2FSentinelFlow%2Fbadges%2Fbackend-coverage.json)](docs/guides/ci-cd.md#what-blocks-a-merge)
[![Dashboard coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fm4milaad%2FSentinelFlow%2Fbadges%2Fdashboard-coverage.json)](docs/guides/ci-cd.md#what-blocks-a-merge)

[Try it](#try-it) · [Connect your services](#connect-your-services) · [Dashboard](#dashboard) · [Security](#security) · [Documentation](#documentation)

</div>

Your services ask SentinelFlow before they do something: may `user:42` have one more? It answers in a few milliseconds, and it gives the same answer no matter which of its instances you ask, because they count together in Redis.

<p align="center">
  <a href="docs/media/sentinelflow-demo.mp4">
    <img src="docs/media/sentinelflow-demo.jpg" width="640" alt="SentinelFlow allows 10 requests and returns HTTP 429 for the rest">
    <br>
    <strong>▶ Watch the SentinelFlow demo (22 seconds)</strong>
  </a>
</p>

What makes it more than a counter:

- **Ready for your stack.** [Libraries](clients/README.md) for Spring Boot, Node.js and Python tell "no" from "not reachable", and you choose what happens in an outage. [NGINX and Envoy](deploy/gateways/README.md) need only a configuration, and your services no change.
- **Try a limit before it hurts anyone.** In [test mode](docs/guides/choosing-a-limit.md#try-it-on-real-traffic-first) a limit counts on real traffic and shows whom it would have refused.
- **A dashboard that people can work with.** It is inside the server, with accounts, three roles, and a record of who changed what.
- **API keys for each team**, with an end date, and only for the limits of that team.
- **It tells you.** [Alerts](docs/guides/configuration.md#alerts) go to Slack, Discord or any web address, and reports are made every day, week or month.
- **Limits that follow the situation:** [the time](docs/guides/schedules.md), [the country](docs/guides/geographic-rate-limiting.md), [how your services are doing](docs/guides/adaptive-rate-limiting.md), or [an attack](docs/guides/configuration.md#abuse-blocking).

## Try it

With Docker and a clone of this repository:

```bash
cd deploy/compose
cp .env.example .env      # set API_KEYS and ADMIN_PASSWORD
docker compose up -d
```

Ask for a request:

```bash
curl -X POST http://localhost:8080/api/ratelimit/check \
  -H "Content-Type: application/json" \
  -d '{"key": "user:42", "apiKey": "your-api-key"}'
```

```json
{"key":"user:42","tokensRequested":1,"allowed":true,"limit":10,"remaining":9,"resetAfterMs":500}
```

Repeat it quickly, and after ten times the answer is `429`. Then open [localhost:8080](http://localhost:8080), sign in with `admin` and your password, and watch it happen.

<details>
<summary>Without Docker</summary>

You need Java 25, and Redis on `localhost:6379`. Without Redis, the server counts in its own memory.

```bash
wget https://github.com/m4milaad/SentinelFlow/releases/download/v2.1.0/sentinelflow-2.1.0.jar
export API_KEYS=your-api-key ADMIN_PASSWORD=your-admin-password
java -jar sentinelflow-2.1.0.jar
```

There is also an image, `ghcr.io/m4milaad/sentinelflow:2.1.0`, and `SHA256SUMS` in each release. To build everything yourself, see [CONTRIBUTING.md](CONTRIBUTING.md).

</details>

## Connect your services

Spring Boot:

```java
@GetMapping("/search")
@RateLimited(key = "'search:' + #user")   // 429 with Retry-After over the limit
public List<Result> search(@RequestParam String user) { ... }
```

Express:

```js
app.use("/api", limiter.middleware((req) => `user:${req.user.id}`));
```

Python:

```python
if not limiter.check(f"user:{user_id}").allowed:
    return "Too many requests", 429
```

[How to install them](clients/README.md). For anything else there is the [HTTP API](docs/guides/api.md#checks), and [a file for Go](docs/examples/go.md).

Then set the limits in the dashboard, or from a script:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/admin/auth/token -H "Content-Type: application/json" \
  -d '{"username": "admin", "password": "your-admin-password"}' | jq -r .token)

# Everybody may do 100 requests at once and 10 per second after that
curl -X POST 'http://localhost:8080/api/ratelimit/config/patterns/user:*' \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"capacity": 100, "refillRate": 10}'
```

It applies to the next request, and is still there after a restart. [Choosing a limit](docs/guides/choosing-a-limit.md) compares the algorithms and shows how employees share the limit of their company. The [recipes](docs/examples/README.md) solve whole problems, such as password guessing or paid plans.

## Dashboard

![Traffic, keys over their limit and the busiest keys](apps/dashboard/public/screenshots/dashboard-preview.png)

| | |
|---|---|
| **Configuration** | Limits for everybody, groups and single keys, with test mode, templates, import and export |
| **Keys** | API keys with their use and end date, the keys in use, and the latest checks |
| **Scheduling, Adaptive** | Limits at certain times, and what the automatic rules did and why |
| **Analytics** | 70 days of traffic, and reports |
| **Load testing** | Real requests in five patterns, and how much gets through |
| **Alerts, Blocked, Changes** | Who is told, who is blocked, and who changed what |
| **Algorithms** | The algorithms side by side on the same traffic |

<details>
<summary>More pictures</summary>

![Limits](apps/dashboard/public/screenshots/configuration-preview.png)
![API keys](apps/dashboard/public/screenshots/api-keys-preview.png)
![Analytics](apps/dashboard/public/screenshots/analytics-preview.png)
![A load test](apps/dashboard/public/screenshots/load-testing-preview.png)
![Algorithms](apps/dashboard/public/screenshots/algorithms-preview.png)

</details>

## How it works

```mermaid
flowchart LR
    S[Your services] -->|may user:42?| A[SentinelFlow]
    G[NGINX or Envoy] -->|may this address?| B[SentinelFlow]
    A <--> R[(Redis)]
    B <--> R
    P[People] -->|dashboard| A
    A -->|alerts| C[Slack, Discord, ...]
```

One script inside Redis decides and counts in a single step, so two instances never spend the same token. If a request has several limits, it uses all of them or none.

**When Redis is away**, each instance counts alone until it is back, or lets everything pass, or refuses everything: [your choice](docs/guides/configuration.md#when-redis-is-away). The [design decisions](docs/adr/README.md) say why.

### How fast

About 20,000 checks per second with one instance on 4 CPU threads of a laptop, half of them answered within 3 ms and 99% within 19 ms, with 64 connections that never pause. Repeated runs were between 14,000 and 20,000. [All numbers](docs/guides/performance.md), and a script to measure your own machine. Several instances together have not been measured.

## Security

- Every check needs an API key, and everything else an account. Only health, the numbers for Prometheus and the API documentation are public.
- API keys are saved as SHA-256 fingerprints, passwords as BCrypt.
- Without a profile, only your own computer may ask. The `production` profile does not start with missing secrets.
- `X-Forwarded-For` is ignored until you say that a proxy of yours sets it.
- Each change to the code is checked with CodeQL, Trivy, Gitleaks and SpotBugs, see the [pipeline](docs/guides/ci-cd.md).

[Before real traffic](docs/deployment/README.md#before-real-traffic) is a list of what to do before you go live.

## Documentation

| | |
|---|---|
| Use it | [Choosing a limit](docs/guides/choosing-a-limit.md) · [Recipes](docs/examples/README.md) · [Libraries](clients/README.md) · [Gateways](deploy/gateways/README.md) · [API](docs/guides/api.md) |
| Change limits by themselves | [Schedules](docs/guides/schedules.md) · [Countries](docs/guides/geographic-rate-limiting.md) · [Adaptive](docs/guides/adaptive-rate-limiting.md) |
| Run it | [Deployment](docs/deployment/README.md) · [Kubernetes](deploy/kubernetes/README.md) · [Settings](docs/guides/configuration.md) · [Runbook](docs/runbook/README.md) · [Performance](docs/guides/performance.md) · [Load testing](docs/guides/load-testing.md) |
| Work on it | [Contributing](CONTRIBUTING.md) · [Pipeline](docs/guides/ci-cd.md) · [Releases](docs/guides/releasing.md) · [Design decisions](docs/adr/README.md) · [Changelog](CHANGELOG.md) |

A running server shows its API at [/swagger-ui/index.html](http://localhost:8080/swagger-ui/index.html) and as [/v3/api-docs](http://localhost:8080/v3/api-docs).

### Project structure

```
apps/server       The Java server. One package per feature
apps/dashboard    The React dashboard, which is built into the server
clients           Libraries for Spring Boot, Node.js and Python
deploy            Docker Compose, Kubernetes, gateways, Prometheus and Grafana
docs              Everything linked above
tools             Scripts for the pipeline, backups, deployment and the benchmark
```

Questions and bugs: [GitHub issues](https://github.com/m4milaad/SentinelFlow/issues).

## License

This project is licensed under the Apache License 2.0, see [LICENSE](LICENSE). Versions up to 2.1.0 were published under the MIT License.

The parts that come from distributed-rate-limiter stay under the MIT License of their author, see
[THIRD-PARTY-NOTICES](THIRD-PARTY-NOTICES).
