# ADR-006: Adaptive limits by fixed rules

## Status
Accepted. Rewritten for the release after 2.1.

## Context
A fixed limit is wrong in two cases: when the service behind it cannot take its normal load, and when one key suddenly takes far more than its share. Operators want the limit to react before they do, and want to know why it did.

## Decision
One class, `AdaptiveLimits`, decides from two signals:

- **Health reports.** Services send their CPU, error rate and response time. SentinelFlow answers before a request is made and never sees how it went, so it cannot measure this. Its own load says nothing about them.
- **Traffic.** `TrafficWatch` keeps a running mean and variance per key, about 200 bytes, instead of a history. Abuse blocking uses the same numbers.

Six fixed rules turn them into a factor on the configured limit, see the [guide](../guides/adaptive-rate-limiting.md#the-rules). Each answer names the rule that decided.

## Why it is like this
- **Each change starts from the configured limit.** Steps that build on each other can run away, and nobody can tell later where a limit came from.
- **Limits only go up with proof.** Silence may mean that a service is down.
- **Less traffic than usual is not a problem.** Until 2.1 it lowered limits too.
- **The latest seconds are not part of "usual"** until they are over, and an alarm is never learned. Otherwise an attack would soon be normal.

## Rejected
- **A trained model.** It needs data that a new installation does not have, and cannot say why it decided.
- **Trends, seasons and behaviour profiles.** Until 2.1 the server collected them, but no rule ever used them.
- **Reading the metrics of services from Prometheus.** It needs a Prometheus and a query for each service.

## Consequences
- Traffic is learned by each instance for itself and is gone after a restart. Health reports and limits set by hand are shared in Redis.
- Two instances can judge the same key differently for a while.
