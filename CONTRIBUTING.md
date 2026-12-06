# Contributing

Bug reports, ideas and pull requests are welcome. For anything larger than a fix, open an [issue](https://github.com/m4milaad/SentinelFlow/issues) first, so that you do not write code that does not fit.

## Set up

You need Java 25, Node.js 24 and Docker.

```bash
git clone https://github.com/m4milaad/SentinelFlow.git
cd SentinelFlow
docker run -d -p 127.0.0.1:6379:6379 redis:8-alpine

cd apps/server
API_KEYS=dev ADMIN_PASSWORD=dev-password ./mvnw spring-boot:run     # localhost:8080

cd ../dashboard      # in another terminal
npm ci
npm run dev          # localhost:5173, changes show at once
```

To get one JAR with the dashboard inside, run `npm run build` in `apps/dashboard`, and then `./mvnw package` in `apps/server`.

## Where things are

The packages of the server are features, not kinds of classes. Everything about schedules, from the endpoint to the saved record, is in `schedule`.

| Package in `io.sentinelflow` | |
|---|---|
| `ratelimit` | The algorithms, in Redis (`scripts/check-limits.lua`) and in memory, and which limit applies. `ratelimit.api` has the endpoints |
| `schedule`, `geo`, `adaptive` | What changes a limit by itself |
| `security` | API keys and addresses. `security.admin` has accounts and sign-in, `security.abuse` the blocking |
| `history`, `alerts`, `monitoring`, `loadtest` | Traffic history, access log and reports, alerts, metrics, load tests |
| `platform` | What they share. `SavedMap` is for settings that all instances must have |

In the dashboard, `src/pages` has one file per page, and every call to the server is in `src/services/rateLimiterApi.ts`.

Things that are easy to miss:

- A new package with endpoints must be added to `ApiExceptionHandler`, or its errors look different.
- An algorithm exists twice, in Lua and in Java. `RedisGroupCheckTest` checks that both answer the same.
- What is saved in Redis must still be readable after an update. Do not rename the fields of a saved record.
- New endpoints belong in [api.md](docs/guides/api.md) or the page of their feature. A test fails if one is missing.

## Before you open a pull request

```bash
cd apps/server && ./mvnw clean verify spotbugs:check pmd:check
cd ../dashboard && npm run typecheck && npm run lint && npm run test:coverage && npm run build
```

- Every new or changed line of code needs a test. Test what somebody would notice, not how it is built.
- Add a line to `[Unreleased]` in the [changelog](CHANGELOG.md) if users will notice the change.
- Write the docs for somebody who uses SentinelFlow for the first time: short sentences, real examples, no advertising.
- Comments say why. The code says what.
- Start the commit message with `feat:`, `fix:`, `docs:`, `test:`, `refactor:` or `chore:`.

Pull requests go to `main`. The [pipeline](docs/guides/ci-cd.md) runs all checks, and its page says what to do when one fails.

## Security problems

Please do not write the details into a public issue. Open one that only says that you found a security problem, and you will get a private way to send the rest.

## License

What you contribute is under the [Apache License 2.0](LICENSE).
