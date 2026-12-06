# Making a release

Everything after the tag runs in the [pipeline](../../.github/workflows/ci-cd.yml): all checks, the Docker image for amd64 and
arm64, and the GitHub release with its files.

1. Set the version in these places:

   | File | What |
   | --- | --- |
   | `apps/server/pom.xml`, `clients/java/pom.xml` | `<version>` |
   | `clients/node/package.json`, `clients/python/pyproject.toml` | `version` |
   | `deploy/kubernetes/base/deployment.yaml`, `deploy/kubernetes/environments/prod/kustomization.yaml` | image version and labels |
   | `README.md`, `deploy/kubernetes/README.md`, `clients/README.md` | download links and examples |

   `./mvnw test -Dtest=VersionTest` in `apps/server` says which one you forgot.

2. In [CHANGELOG.md](../../CHANGELOG.md), rename `[Unreleased]` to `[x.y.z] - date`. The text below it becomes the release notes.

3. Merge that into `main` and wait until the pipeline is green. Then:

   ```bash
   git tag -a vx.y.z -m "SentinelFlow x.y.z"
   git push origin vx.y.z
   ```

The release then has the server JAR (the same one as in the image, with the dashboard inside), the three client
libraries and `SHA256SUMS`. The image is `ghcr.io/m4milaad/sentinelflow:x.y.z`, and `:x.y` always points to the latest fix.

To run it, see the [deployment guide](../deployment/README.md) and [deploy/kubernetes/README.md](../../deploy/kubernetes/README.md).

## If something goes wrong

- A check failed: nothing was published. Fix it on `main`, delete the tag (`git push --delete origin vx.y.z`) and tag again.
- The release has a bug: release a new version. Do not move a tag that people may already use.
