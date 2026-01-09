# ADR-002: All state in Redis, and what happens without it

## Status
Accepted. Rewritten for the release after 2.1.

## Context
A limit must hold for all instances together. Limits, API keys, schedules, history and the rest must survive a restart. And a limiter that is down must not take down what it protects.

## Decision
- Redis is the only thing to run next to SentinelFlow. It has the counters and everything that people save.
- Counters expire by themselves. Saved settings do not, so Redis needs the policy `volatile-lru`, which only deletes what expires.
- Every instance keeps the saved settings in memory and looks for changes every 5 seconds. A check does not wait for them.
- When Redis does not answer, `ratelimiter.redis.on-failure` decides: count in memory (`LOCAL`), let everything through (`ALLOW`) or refuse everything (`BLOCK`). The instance goes back to Redis by itself.
- Changes to settings are refused with `503` while Redis is away.

## Why it is like this
- **No second database.** The settings are a few hundred entries, and the history is counted in steps and bounded.
- **`LOCAL` is the default.** Limits that are a bit too generous for some minutes hurt less than an outage or no limits.
- **Changes are refused rather than kept in memory.** Otherwise instances would disagree afterwards, and nobody could say which one is right.
- **API keys are saved as fingerprints.** Who can read Redis cannot use them.

## Rejected
- **Instances that tell each other their counts.** Limits would be exceeded until the others have heard.
- **A short cache of decisions.** It saves the way to Redis, but allows more than the limit, and how much depends on the number of instances.

## Consequences
- Each check waits for one answer from Redis, so it should be close.
- With `LOCAL` and three instances, a caller can get up to three times the limit while Redis is away.
- On a Redis Cluster, limits that are decided together must be on one node. Shared limits therefore all are on the same one.
