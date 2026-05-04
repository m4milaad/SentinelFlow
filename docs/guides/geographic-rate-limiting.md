# Limits by country

A country rule gives callers from some countries their own limit. Where a rule matches, it replaces the normal limit of the key. Everybody else keeps the normal limit.

It is on by default and does nothing until you add a rule. `ratelimiter.geographic.enabled=false` turns it off, and its API then answers `404`.

## Add a rule

Rules are managed with the API, as an operator. Get a `$TOKEN` from `POST /admin/auth/token`.

```bash
curl -X POST http://localhost:8080/api/ratelimit/geographic/rules \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"id": "nordics", "name": "Nordic shops", "keyPattern": "shop:*",
       "countries": ["DK", "FI", "IS", "NO", "SE"],
       "limits": {"capacity": 200, "refillRate": 20}}'
```

Only `limits` is required. What you leave out matches everything.

| Field | Meaning |
|---|---|
| `id` | A rule with the same id is replaced. Without one, the server makes one up |
| `name` | Shown by `/detect` |
| `keyPattern` | Which keys, `*` stands for any text |
| `countryCode` or `countries` | One country, or a list of them, as two-letter codes |
| `region` | Exactly as your CDN sends it. Cloudflare sends the continent, like `EU` |
| `complianceZone` | A group of countries, see below |
| `limits` | `capacity`, `refillRate` and optionally `algorithm` and `cleanupIntervalMs` |
| `priority` | If several rules match, the highest one decides. The default is 0 |
| `validFrom`, `validUntil` | When the rule applies, like `2027-11-26T00:00:00Z`. Times without a zone are UTC |
| `enabled` | `false` keeps the rule without using it |

Each country counts for itself: with the rule above, a key used from Sweden and from Norway has 200 tokens in each.

Rules are saved in Redis. They survive a restart and reach every instance within 5 seconds.

### Zones

| Zone | Countries |
|---|---|
| `GDPR` | The EU, Iceland, Liechtenstein and Norway |
| `CCPA` | California. Needs a header that names the state, such as the one of CloudFront |
| `PIPEDA` | Canada |
| `LGPD` | Brazil |
| `PDPA_SG` | Singapore |
| `DPA_UK` | The United Kingdom |

A zone only groups countries. It does not make anything compliant with a law.

## How the country is found

SentinelFlow does not look up addresses. It reads the headers that a CDN adds, and the first sender in this list that names a country decides:

| Sender | Country | Also read |
|---|---|---|
| Cloudflare | `CF-IPCountry` | `CF-IPContinent`, `CF-IPCity`, `CF-Timezone` |
| CloudFront | `CloudFront-Viewer-Country` | `CloudFront-Viewer-Country-Region` |
| Azure | `X-MS-Country-Code` | |
| Any other | `X-Country-Code`, `X-Country` or `X-GeoIP-Country` | `X-Region`, `X-City`, `X-Timezone` |

If your service calls SentinelFlow for its callers, the headers of the CDN end at your service. Pass them on in the request:

```json
{"key": "shop:42", "tokens": 1, "clientInfo": {"headers": {"CF-IPCountry": "SE"}}}
```

Or name the place yourself, which counts only if no header names a country: `"clientInfo": {"countryCode": "SE", "region": "EU"}`.

Without any of this the country is `UNKNOWN`, or `LOCAL` for a private address, and rules with a country or zone do not match.

**Let only your CDN set these headers.** A caller who reaches SentinelFlow or your service directly can claim any country. VPNs and Tor are not detected, `vpnOrProxy` is always `false`.

## Try it out

`/detect` shows what the server makes of a request, and which rules cover that country:

```bash
curl -H "Authorization: Bearer $TOKEN" -H "CF-IPCountry: SE" \
  http://localhost:8080/api/ratelimit/geographic/detect
```

When a rule decides a check, the answer says so:

```json
{
  "key": "shop:42",
  "tokensRequested": 1,
  "allowed": true,
  "appliedRule": "geo:SE:GDPR",
  "geoInfo": {
    "detectedCountry": "Sweden",
    "complianceZone": "GDPR",
    "appliedLimits": {"capacity": 200, "refillRate": 20, "algorithm": "TOKEN_BUCKET"},
    "detectionSource": "CDN_HEADER_CLOUDFLARE"
  }
}
```

If you see no `geoInfo`, no rule matched. Check the country with `/detect`, then the `keyPattern`, `enabled` and the dates of the rule.

## API

All paths start with `/api/ratelimit/geographic`.

| Call | What it does |
|---|---|
| `GET /rules` | Lists the rules, the one that wins first |
| `POST /rules` | Adds or replaces a rule. `400` says what is wrong with it |
| `DELETE /rules/{ruleId}` | Deletes a rule, `404` if there is none |
| `GET /detect?sourceIP=` | Shows the country of this request or of an address |
| `GET /stats` | The number of rules |
| `POST /cache/clear` | Does nothing any more, kept for old scripts |
