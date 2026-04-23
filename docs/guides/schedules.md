# Limits at certain times

A schedule replaces the limit of a key or pattern while it is in force. Add one on the Scheduling page of the dashboard, or with the API.

## Every week

```bash
curl -X POST http://localhost:8080/api/ratelimit/schedule \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"name": "nightly-import", "keyPattern": "import:*", "type": "RECURRING",
       "cronExpression": "0 0 1 * * MON-FRI", "durationMinutes": 180, "timezone": "Europe/Berlin",
       "limits": {"capacity": 5000, "refillRate": 500}}'
```

From Monday to Friday this starts at 1:00 in Berlin and lasts three hours. The cron expression has six fields: second, minute, hour, day, month, day of the week. Without `timezone` it is UTC.

## Once

```json
{"name": "sale", "keyPattern": "shop:*", "type": "ONE_TIME",
 "startTime": "2027-11-26T08:00:00Z", "endTime": "2027-11-29T23:00:00Z",
 "limits": {"capacity": 1000, "refillRate": 200}}
```

`limits` can also have an `algorithm` and [`windowSeconds`](choosing-a-limit.md#how-long-a-window-is).

## Right now

An emergency limit starts at once and ends by itself:

```bash
curl -X POST http://localhost:8080/api/ratelimit/schedule/emergency \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"keyPattern": "ip:*", "capacity": 5, "refillRate": 1, "duration": "PT30M", "reason": "Attack"}'
```

`duration` is one hour if you leave it out, and without `keyPattern` it is for all keys.

## When several fit

1. A schedule for the exact key wins over one for a pattern.
2. Then the higher `priority` wins. An emergency limit has 1000, others 0 if you set none.
3. Then the longer pattern.

A schedule is saved in Redis. It applies at once on the server that got it, and within 5 seconds on the others.

## API

All paths start with `/api/ratelimit/schedule`.

| Call | What it does |
|---|---|
| `GET /`, `GET /{name}` | All schedules, or one. `active` says whether it is in force now |
| `POST /` | Add one. Replaces a schedule with the same name |
| `POST /emergency` | Add an emergency limit |
| `PUT /{name}` | Change one |
| `POST /{name}/deactivate`, `POST /{name}/activate` | Pause and resume |
| `DELETE /{name}` | Delete |
