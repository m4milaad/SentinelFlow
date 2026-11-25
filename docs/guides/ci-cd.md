# CI/CD pipeline

Every check runs on GitHub Actions with free tools. The only credential is the `GITHUB_TOKEN` that GitHub creates for each run: there are no accounts, API tokens or licences to set up.

## Workflows

| File | Runs on | Purpose |
| --- | --- | --- |
| [`ci-cd.yml`](../../.github/workflows/ci-cd.yml) | Pull requests, pushes to `main` and `develop`, version tags, weekly, by hand | Build, tests, coverage, static analysis, dependencies, load test, Docker image, client libraries, release |
| [`security.yml`](../../.github/workflows/security.yml) | Pull requests, pushes to `main`, weekly, by hand | CodeQL and the search for credentials |
| [`dependabot.yml`](../../.github/dependabot.yml) | Weekly | Update pull requests for Maven, npm, Docker and GitHub Actions |

The weekly runs find vulnerabilities that became known after the last change.

### Jobs

| Job | What it does | Artifact |
| --- | --- | --- |
| Test & Code Coverage | Compiles, runs all backend tests with Redis, checks coverage with JaCoCo | `test-results` |
| Dashboard | npm audit, type check, ESLint, Vitest with coverage, production build | `dashboard-coverage` |
| Static Analysis | SpotBugs, PMD, Checkstyle | `static-analysis` |
| Dependency Security Scanning | Trivy on Maven and npm dependencies, the Dockerfile and the Kubernetes files | `security-repository` |
| Load Testing | Basic load test and stress test against a running server | `load-test-results`, `gatling-reports` |
| Docker Image | Builds the image and scans it with Trivy | `security-image` |
| Client Libraries | Runs the Spring Boot, Node.js and Python clients against that image, Spring Boot in both supported versions | |
| Publish Docker Image | Pushes to GitHub Container Registry, only for version tags and on request, after all checks passed | |
| GitHub Release | Only for version tags, after everything passed. See [releasing.md](releasing.md) | |
| Quality Gate | Fails when any job above failed | |
| Coverage Badges | Updates the numbers in the README, only for runs on `main` | |
| CodeQL | Security analysis of Java and TypeScript | Security tab |
| Secret Scan | Gitleaks on the whole history | `secret-scan` |

Each run has a summary page with the numbers. Artifacts are at the bottom of the same page and are kept for 14 days, also when a check failed.

## What blocks a merge

| Check | Limit | Set in |
| --- | --- | --- |
| Compiling, type check, all tests, builds | Must pass | |
| Backend coverage | 80% of lines, 70% of branches | `apps/server/pom.xml` |
| Dashboard coverage | 89% of lines, 88% of statements, 83% of functions, 78% of branches | `apps/dashboard/vite.config.ts` |
| Coverage of new lines | Every new or changed line with code, in pull requests | `tools/ci/report.py` |
| ESLint | No errors and no warnings | `apps/dashboard/eslint.config.js` |
| SpotBugs, PMD | No findings | `spotbugs-exclude.xml`, `pmd-ruleset.xml` in `apps/server/quality` |
| Vulnerabilities | None that has a fix, at any severity | `tools/ci/report.py` |
| Unsafe settings in Docker and Kubernetes files | None that is high or critical | `tools/ci/report.py` |
| Credentials | None | `.gitleaksignore` |

The dashboard limits are just below what the tests reach today. Raise them when coverage grows, never lower them.

Shown, but not blocking:

- Vulnerabilities without a fix, because there is no update to install. They are listed in the summary.
- Checkstyle, because the code has never followed that style.

GitHub only refuses the merge once the [repository settings](#repository-settings) require these checks.

## Run the checks locally

Backend, in `apps/server`, with Java 25 and Docker:

```bash
./mvnw clean verify                                          # tests and coverage limits
./mvnw compile spotbugs:check pmd:check checkstyle:checkstyle
```

Dashboard, in `apps/dashboard`, with Node.js 24:

```bash
npm ci
npm audit --audit-level=low
npm run typecheck
npm run lint                 # npm run lint:fix repairs what it can
npm run test:coverage        # npm run test:watch while you work
npm run build
```

Security, with Docker. Run `./mvnw dependency:resolve` in `apps/server` first, because Trivy reads the versions from `~/.m2`:

```bash
docker run --rm -v "$PWD:/src" -v "$HOME/.m2:/root/.m2" -w /src aquasec/trivy:0.77.0 \
  fs --scanners vuln,misconfig --ignorefile .trivyignore.yaml .

docker build -f apps/server/Dockerfile -t sentinelflow:scan .
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock aquasec/trivy:0.77.0 image --scanners vuln sentinelflow:scan

docker run --rm -v "$PWD:/repo" ghcr.io/gitleaks/gitleaks:v8.30.1 git /repo --redact
```

Workflow files:

```bash
docker run --rm -v "$PWD:/repo" -w /repo rhysd/actionlint:1.7.12
python3 -m unittest discover -s tools/ci
```

## Reports

| Report | After a local run | In the artifact |
| --- | --- | --- |
| Backend coverage | `apps/server/target/site/jacoco/index.html` | `test-results` |
| Dashboard coverage | `apps/dashboard/coverage/index.html` | `dashboard-coverage` |
| SpotBugs | `apps/server/target/site/spotbugs.html` | `static-analysis` |
| Trivy | Terminal | `security-repository`, `security-image`: text, JSON and SARIF |

Trivy and CodeQL findings are also under **Security > Code scanning**.

## When a check fails

| Message | What to do |
| --- | --- |
| Coverage checks have not been met | Add tests for the code you changed. The coverage report shows which lines did not run. |
| Coverage of new lines | The summary lists each line. For Java, all branches of the line must run. |
| A vulnerability with a fix | Update the package to the version in the "Update to" column. For a package that comes with another one, set its version in `pom.xml` or under `overrides` in `package.json`. |
| A vulnerability in the Docker image | Update the base image in the `Dockerfile`. For an Alpine package, delete the Actions caches and run again: the cached layer has the old version. |
| An unsafe setting | Follow the "What to do" column. |
| Secrets | Revoke the credential first. It is public as soon as it is pushed, and removing it from the code does not change that. |
| CodeQL alert | Open it under **Security > Code scanning**. It shows the path of the data and an example of a fix. |

### Exceptions

Only for findings that are wrong or cannot be fixed, always with the reason:

- **Trivy:** `.trivyignore.yaml`, with a path or package and an `expired_at` date of at most 90 days. The build fails again after that date. Accepted findings stay in the summary.
- **Gitleaks:** `.gitleaksignore`, one exact finding per line, only for text that never was a credential.
- **SpotBugs:** `apps/server/quality/spotbugs-exclude.xml`.
- **CodeQL:** dismiss the alert in the Security tab, with a comment. One rule is off, `java/log-injection`: the reason is in `security.yml`.

## Docker image

The pipeline pushes to `ghcr.io/m4milaad/sentinelflow` for a version tag (`v1.2.3`), or when you start the workflow by hand with "Build and push Docker image". Tags are the version for a version tag, and otherwise the branch, the branch with the commit, and `latest` on `main`. Images are for amd64 and arm64. The scan covers the amd64 image; the arm64 one has the same JAR and Alpine packages.

## Dependency updates

Dependabot opens pull requests on Mondays. Minor and patch versions come together, each major version on its own. They run the same checks as any other pull request, and nothing is merged automatically. Read the release notes before merging a major version.

`./mvnw org.owasp:dependency-check-maven:check` is still there for a second opinion, but it is not part of the pipeline: without an API key it downloads the vulnerability database for a long time.

## Repository settings

Workflows cannot switch these on. An administrator does it once:

1. **Settings > Advanced Security**
   - Enable Dependabot alerts and Dependabot security updates.
   - Enable Secret Protection and push protection.
   - Leave the default setup of CodeQL off. `security.yml` replaces it, and both together fail.
2. **Settings > Rules > Rulesets > New branch ruleset**, enforcement active, target the default branch
   - Require a pull request before merging. Direct pushes to `main` stop working.
   - Require status checks: `Quality Gate`, `Secret Scan`, `CodeQL (java-kotlin)`, `CodeQL (javascript-typescript)`.
   - Require code scanning results: CodeQL. Not Trivy: pull requests from forks and Dependabot cannot upload its results, and `Quality Gate` already covers it.
   - Do not include the `badges` branch: the pipeline writes to it.
3. **Settings > Actions > General**
   - Workflow permissions: read repository contents. The jobs that need more ask for it.
   - Require approval for workflows from outside collaborators.
