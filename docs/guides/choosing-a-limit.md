# Choosing a limit

Every check names a key, such as `user:42`. This page is about what the limit of a key should look like.

## Which key

A key is any text. Start it with what it is about, so that one pattern covers all of its kind:

| You want to limit | Key | Limit set for |
|---|---|---|
| Each signed-in user | `user:42` | `user:*` |
| Each address, for example in a gateway | `ip:203.0.113.9` | `ip:*` |
| Attempts to sign in to one account | `login:ada@example.com` | `login:*` |
| What a customer pays for | `plan:pro:acme` | `plan:pro:*`, `plan:free:*` |
| Calls to a service that you do not own | `out:payments` | `out:payments` |

The limit of one exact key wins over patterns, the longest matching pattern over the others, and the default is for the rest.

## Which algorithm

| `algorithm` | `capacity` is | `refillRate` is | Good for |
|---|---|---|---|
| `TOKEN_BUCKET` (default) | The most that can be used at once | Tokens that come back per second | Nearly everything: short bursts are fine, the average is limited |
| `LEAKY_BUCKET` | How full it may get | Tokens that drain per second | The same numbers, thought of from the side of a service that empties a queue |
| `SLIDING_WINDOW` | The most in any window | Not used | No more than this in an hour or a month, wherever you start to count |
| `FIXED_WINDOW` | The most per window | Not used | A number that starts again for everybody at the same moment, such as "1000 per day". Twice the limit can pass around that moment |

Nothing is ever put in a queue: every check is answered at once with yes or no, also with the leaky bucket.

**Example.** 100 requests at once and 10 per second in the long run is `{"capacity": 100, "refillRate": 10}`. Somebody who used everything can do one request after 0.1 seconds and has the full 100 back after 10 seconds.

Requests can cost more than one token. Let an expensive search ask for 5, and a cheap one for 1, and both share one limit.

The algorithm hardly changes the speed. Per key, a token bucket takes about 130 bytes in Redis, and a sliding window at most about 1.6 KB, however long it is and however much it lets through.

### How long a window is

Set `windowSeconds` for a window of any length. 10,000 requests in 30 days:

```json
{"capacity": 10000, "algorithm": "SLIDING_WINDOW", "windowSeconds": 2592000}
```

Without it, a sliding window lasts 1 second and a fixed one 1 minute. The other algorithms ignore it.

- **Fixed windows** start at the same moments for everybody, in UTC: an hour at the full hour, a day at midnight, and 7 days on a Thursday, because they are counted from January 1, 1970. Months have different lengths, so there is no window for "until the end of the month".
- **Sliding windows** give back what was used one window later. They remember requests in steps of a 60th of the window, so it can take up to that much longer: half an hour for a day. More than the limit never gets through.
- **A longer window** keeps what was used, except requests that had already left the shorter one. A fixed window that gets shorter starts at zero.
- **Long windows need Redis.** Without it, a restart forgets what was used.

## Try it on real traffic first

With `testMode` a limit counts and reports, but refuses nobody:

```bash
curl -X POST "http://localhost:8080/api/ratelimit/config/patterns/user:*" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"capacity": 100, "refillRate": 10, "testMode": true}'
```

Look at the dashboard after a day: it shows per key what would have been refused. When the number is right, send the same again without `testMode`.

## Several limits for one request

A check can bring several limits along. They are decided in one step, so a request that one of them refuses uses up none of the others.

```bash
curl -X POST http://localhost:8080/api/ratelimit/check -H "Content-Type: application/json" -d '{
  "key": "user:42", "apiKey": "your-api-key", "tokens": 1,
  "algorithm": "COMPOSITE",
  "compositeConfig": {
    "combinationLogic": "ALL_MUST_PASS",
    "limits": [
      {"name": "own",     "algorithm": "TOKEN_BUCKET", "capacity": 50,   "refillRate": 5},
      {"name": "company", "algorithm": "TOKEN_BUCKET", "capacity": 2000, "refillRate": 200, "key": "org:acme"}
    ]
  }
}'
```

The second limit has a `key`, so everybody at Acme shares it. Without one, a limit belongs to the key of the request. Send the same numbers for a shared limit every time, because each request brings its own. The API key must be allowed to use the shared key too.

| `combinationLogic` | The request passes when |
|---|---|
| `ALL_MUST_PASS` | every limit has room |
| `ANY_CAN_PASS` | one has room. Only the first with room is charged |
| `WEIGHTED_AVERAGE` | those with room have at least half of all `weight`, 1 each if not set. An entry above 0 in `weights`, such as `{"daily": 3}`, replaces the `weight` of the limit with that name |
| `HIERARCHICAL_AND`, `PRIORITY_BASED` | every limit has room, the same as `ALL_MUST_PASS` |

The answer has `componentResults` with the state of each limit, and `limitingComponent` with the one that refused.

A limit here can have `windowSeconds` too. "Not more than 20 per second, and 10,000 in 30 days" is in the [recipes](../examples/README.md#a-monthly-allowance).

## When one number is not enough

| Situation | Use |
|---|---|
| Less at night, more on a sale | [A schedule](schedules.md) |
| Callers from some countries | [Country rules](geographic-rate-limiting.md) |
| Your service is overloaded right now | [Adaptive limits](adaptive-rate-limiting.md) |
| A campaign next Friday | [A schedule](schedules.md) with a start and an end |
| Somebody attacks | [Abuse blocking](configuration.md#abuse-blocking), or an [emergency limit](schedules.md#right-now) |
