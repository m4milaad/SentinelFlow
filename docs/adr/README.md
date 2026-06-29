# Design decisions

Why SentinelFlow works the way it does. Read the one about a part before you change that part.

| | |
|---|---|
| [001](001-algorithms.md) | Four algorithms in one script, and no queue |
| [002](002-state-in-redis.md) | All state in Redis, and what happens without it |
| [006](006-adaptive-rate-limiting.md) | Adaptive limits by fixed rules |

The missing numbers were merged into 001.

Write a new one when you choose between ways that are hard to change later. Keep it to one page: the problem, the decision, why, what you rejected, and what it costs. When a decision changes, rewrite the page and say so under Status. The history is in git.
