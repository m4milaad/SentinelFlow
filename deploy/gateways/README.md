# Rate limits in the gateway

The gateway asks SentinelFlow before it passes a request on, so your services need no change. Both files were run against
the real programs (NGINX 1.30, Envoy 1.40).

| Gateway | File | Uses |
| --- | --- | --- |
| NGINX | [nginx.conf](nginx.conf) | `auth_request` |
| Envoy | [envoy.yaml](envoy.yaml) | `ext_authz` over HTTP |

Both count per caller address, answer `429` with `Retry-After` over the limit, and let requests through while SentinelFlow
does not answer. Replace the addresses, the API key and the rate limit key. The limit itself is set in SentinelFlow, for
example for the pattern `ip:*`.

The endpoint is `/api/ratelimit/gateway`, see [api.md](../../docs/guides/api.md#check-for-a-gateway). Keep in mind:

- **The gateway must set `X-RateLimit-Key` itself.** If it passes on what the caller sent, callers choose their own limit.
- If another proxy is in front of the gateway, every request comes from that proxy's address. Configure
  [`real_ip`](https://nginx.org/en/docs/http/ngx_http_realip_module.html) in NGINX or `xff_num_trusted_hops` in Envoy.
- Send the SentinelFlow API key over a private network or TLS only.
