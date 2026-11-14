# Kubernetes

Kustomize files for a small development setup and for production.

| | `environments/dev` | `environments/prod` |
|---|---|---|
| Namespace | `rate-limiter-dev` | `rate-limiter` |
| Instances | 1 | 3 to 10, by load |
| Secrets | Fixed ones, for development only | From `secrets.env`, which git ignores |
| Ingress | HTTP | HTTPS. Only `/api` and `/actuator/health` from outside |
| Network | Open | Only the ingress and Prometheus reach the server, only the server reaches Redis |

Both use `base`: the server, one Redis with a volume, and the ingress.

## Production

1. Secrets. All values but the user name should be random, `openssl rand -hex 32`:

   ```bash
   cd deploy/kubernetes/environments/prod
   cp secrets.env.example secrets.env
   ```

2. Your names in `base/ingress.yaml`. There are two: a public one for your services, and an internal one for the dashboard that only private addresses can open. They need the TLS secrets `rate-limiter-tls` and `rate-limiter-internal-tls`, for example from cert-manager.

3. `storageClassName` in `base/redis.yaml` must be one of `kubectl get storageclass`.

4. Look at the result, then apply it:

   ```bash
   kubectl kustomize . | less
   kubectl apply -k .
   kubectl -n rate-limiter rollout status deployment/rate-limiter
   ```

`./tools/deployment/deploy.sh prod IMAGE_TAG=2.1.0` does the last step with checks before and after, and `DRY_RUN=true` only shows what would happen.

## Good to know

- **The third HPA metric**, `http_requests_per_second`, needs a metrics adapter such as prometheus-adapter. Without it the HPA uses CPU and memory and reports the missing one.
- **Settings** are in `base/configmap.yaml`. Changing them needs a restart: `kubectl -n rate-limiter rollout restart deployment/rate-limiter`. Limits are changed in the dashboard and need none.
- **One Redis** is a single point of failure. Checks go on while it is away, see [when Redis is away](../../docs/guides/configuration.md#when-redis-is-away). If that is not enough, use a managed Redis or a cluster: change `spring.data.redis.*` and leave out `base/redis.yaml`.
- **Containers** run without root, without extra rights and with a read-only file system.

## Monitoring

`monitoring/prometheus` has scrape settings and alert rules for a Prometheus in the namespace `monitoring`. Each rule links to its part of the [runbook](../../docs/runbook/README.md). `monitoring/grafana/dashboard.json` can be imported into Grafana.

## Backups

`base/backup-cronjob.yaml` is not part of the setups, because it needs two things from you: an image `backup-tools` with `kubectl` and the AWS command line, and a ConfigMap `backup-scripts` made from `tools/backup`. By hand it works [without them](../../docs/runbook/README.md#backup).
