# Load testing

| You want to know | Use |
|---|---|
| Whether a limit does what you think | The Load testing page of the dashboard |
| Whether a new release is slower | [Gatling, and compare the results](#comparing-releases) |
| How much your hardware can take | `tools/benchmark/run.sh`, see [performance](performance.md) |

## In the dashboard

The server sends real HTTP requests to itself: steady, rising, in steps, with a spike or in bursts. You see every second what passes and how long answers take. Start with the limit you are curious about, use its pattern as the key prefix, and watch when refusals begin. Saved setups make it easy to repeat. The same works with the [API](api.md#load-tests).

These tests do not count in the analytics.

## Gatling

Two simulations in `apps/server/src/test/scala`. `BasicLoadTest` is ordinary use, `StressTest` is far too much of it. They need a server with the API key `api-key-1` and a token of an admin:

```bash
# one terminal, in apps/server
API_KEYS=api-key-1 ADMIN_PASSWORD=load-test-only ./mvnw spring-boot:run

# another one
export LOAD_TEST_ADMIN_TOKEN=$(curl -s -X POST http://localhost:8080/admin/auth/token \
  -H "Content-Type: application/json" -d '{"username": "admin", "password": "load-test-only"}' | jq -r .token)
./mvnw gatling:test -Dgatling.simulationClass=io.sentinelflow.loadtest.BasicLoadTest -Dload.test.maxUsers=100
```

| | `BasicLoadTest` | `StressTest` |
|---|---|---|
| Server | `load.test.baseUrl` | `stress.test.baseUrl` |
| Seconds | `load.test.duration` (30) | `stress.test.duration` (60) |
| Users | `load.test.maxUsers` (50) | `stress.test.maxUsers` (200) |
| Seconds until all users are there | `load.test.rampUp` (10) | `stress.test.rampUp` (20) |
| Fails when | An answer takes over `load.test.responseTime.threshold` ms (500), the average over half of that, or `load.test.successRate.threshold` percent (95) or fewer succeed | The average is over 1 second, or 85% or fewer succeed |

The report is in `target/gatling`. The pipeline runs both against each change and keeps the reports for 14 days.

## Comparing releases

Send the result of each run under the same name. The server compares it with the newest one it has:

```bash
curl -X POST http://localhost:8080/api/performance/baseline/store-and-analyze \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"testName": "checkout", "averageResponseTime": 160, "maxResponseTime": 400,
       "throughputPerSecond": 790, "successRate": 99.5, "commitHash": "c7cd30f"}'
```

```json
{
  "testName": "checkout",
  "hasRegression": true,
  "regressionSeverity": "MAJOR",
  "regressionDetails": ["Response time changed by +45.5%, from 110.00 to 160.00 ms"],
  "currentBaseline": {"...": "what you sent"},
  "previousBaseline": {"...": "the one before"},
  "thresholds": {"responseTimeThreshold": 20.0, "throughputThreshold": 15.0, "successRateThreshold": 5.0}
}
```

By default an average response time up to 20% longer, 15% less throughput and 5% fewer successes are fine. Results that are worse have a severity: `MINOR` up to 1.5 times the threshold, `MODERATE` up to 2, `MAJOR` up to 3, and `CRITICAL` beyond. The worst value counts. `/regression/analyze` takes other thresholds and stores nothing.

The latest 50 results of each name are kept in Redis, so this only helps with a server that stays. The one that the pipeline starts is new each time.

**Compare only runs on the same machine.** Two runs on a laptop can differ by 30% because it got warm.
