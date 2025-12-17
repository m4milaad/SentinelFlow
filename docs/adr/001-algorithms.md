# ADR-001: Four algorithms in one script, and no queue

## Status
Accepted. Rewritten for the release after 2.1, and now includes 003, 004 and 005.

## Context
People ask for different things with "a limit": bursts are fine or not, per second or per minute, one limit or several. More than one instance must be able to decide about the same key at the same moment.

## Decision
- One Lua script, `check-limits.lua`, reads and charges token bucket, leaky bucket, sliding window and fixed window. Redis runs a script without anything in between, so two instances cannot spend the same token.
- The script takes a list of limits. A normal check has a list of one, a composite check several. It looks at all of them first and then charges all or none.
- The token bucket is the default. Two numbers describe it, and short bursts, which real clients have, do no harm.
- The leaky bucket answers at once. It does not hold requests back.
- Windows can have any length. Without one, a sliding window lasts a second and a fixed one a minute, as in the versions before.
- A sliding window adds up the requests of each 60th of its length, and forgets them together when the newest of them leaves.
- Without Redis the same algorithms run in the memory of the instance, in Java.

## Why it is like this
- **One script instead of one per algorithm.** Composite limits need all of them in one step. Separate scripts would charge the first limit before the second refuses.
- **60 parts for a sliding window.** One entry per request is exact, but a month of them does not fit in memory. With 60 parts the limit is still never exceeded, and a token comes back at most a 60th of the window late.
- **The clock of Redis, not of the instances.** Their clocks differ.
- **A refusal writes nothing**, except that old entries of a sliding window are removed. Attacks are mostly refusals, and they should be the cheapest case.
- **Parts of a token are kept.** With rounding, a key that is checked often would never get its tokens back.

## Rejected
- **A queue for the leaky bucket.** It would hold connections open, and the caller's timeout would decide.
- **A sliding window as two counters.** It takes even less memory, but it guesses how the requests of the last window were spread, so it can let too many through or refuse too early.

## Consequences
- A calendar month is not a window, because months have different lengths.
- Around the start of a window, a fixed window lets up to twice its limit through.
- Every algorithm exists twice, in Lua and in Java. Tests compare both.
- On a Redis Cluster the script needs all its keys on one node, see [002](002-state-in-redis.md).
