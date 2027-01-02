# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [2.1.0] - 2027-01-02

### New
- **Alerts** to Slack, Discord or any other web address: when a key keeps hitting its limit, when an API key is about to expire, and when Redis is lost or back. Add them on the Alerts page or with `/api/alerts`. See [Alerts](CONFIGURATION.md#alerts).
- **Reset a counter** without touching the limit, on the Keys page under Active keys or with `POST /admin/keys/reset?key=`.
- **Blocked page:** who is blocked by abuse blocking, why and until when, with a button to unblock.
- The dashboard warns in the last week before an API key expires.

### Fixed
- Behind a proxy or CDN other than Cloudflare and CloudFront, all callers could get the country of the first one, because locations were remembered by the address of the proxy.
- `X-Country-Code` was taken for an Azure header, so the region, city and time zone sent with it were lost.
- `/api/ratelimit/geographic/detect` ignored the header of Azure and some general ones that the check itself uses.

## [2.0.1] - 2026-12-27

### Dashboard
- Animations: the sign-in picture, a short demo of each algorithm, counting numbers, new rows in Latest traffic, and the marker in the menu. They are off for people who asked their system for less motion.
- The menu stays visible while a page loads.

## [2.0.0] - 2026-12-27

### Highlights
- **The dashboard is part of the server.** Open port 8080 of the JAR or the image.
- **Client libraries** for Spring Boot (`@RateLimited`), Node.js and Python, and tested configurations for NGINX and Envoy.
- **About three times as fast:** 14,000 to 20,000 checks per second on 4 CPU threads, before about 5,000. See [PERFORMANCE.md](PERFORMANCE.md).
- **Test mode:** a limit that counts what it would refuse, and refuses nothing.

### Upgrade notes
- **Java 25 is required** to run the JAR or build from source. The Docker image brings its own.
- **Set `API_KEYS`, `ADMIN_PASSWORD` and `ADMIN_JWT_SIGNING_KEY`.** The built-in demo API keys, admin accounts and signing key are gone. The `production` profile refuses to start without them.
- All management endpoints (`/api/**` except `/api/ratelimit/check`, and `/metrics`) now need an admin token.
- Limits now count per key. Before, the caller's IP address was silently part of the key, so each address had its own limit.
- `X-Forwarded-For` is ignored unless `server.forward-headers-strategy=native` is set.
- Redis key names changed, so all counters start at zero once after the upgrade.
- Abuse blocking and the demo geographic rules are off by default.
- Adaptive limits no longer look at the CPU of SentinelFlow itself. They rise only while your services report that they have room, see [ADAPTIVE_RATE_LIMITING.md](docs/ADAPTIVE_RATE_LIMITING.md).
- Kubernetes: the internal ingress now serves the whole server over HTTPS and needs the TLS secret `rate-limiter-internal-tls`.
- A refused key is logged at most once every 10 seconds, not for every request.
- The metrics `spring_security_*` are gone. Measuring every security filter cost more time than the check itself.
- Kubernetes: secrets come from `k8s/environments/prod/secrets.env`; Redis now needs a password.
- The Kubernetes Redis now uses `volatile-lru`. API keys and history are stored in Redis, `allkeys-lru` could delete them.
- The latest 10,000 checks are logged with the caller address. Set `ACCESS_LOG_MAX_ENTRIES=0` to turn that off.

### New for callers
- The answer says how much is left (`limit`, `remaining`, `resetAfterMs`) and when to try again (`retryAfterMs`), also as `X-RateLimit-*` and `Retry-After` headers.
- `/api/ratelimit/gateway` does the same check with headers only.
- Several limits are checked in one step: a request that one of them refuses uses up none of the others. Limits can be shared between keys with `key`, for example for a whole company.
- `ratelimiter.redis.on-failure` says what happens while Redis is down: `LOCAL` (as before), `ALLOW` or `BLOCK`.

### New management features
- API keys can be restricted to some rate limit keys, such as `shop:*`.
- Every change by an admin is recorded: `/admin/changes`, the Changes page and the log.
- Services report their load to `/api/ratelimit/adaptive/health`, and limits follow within 5 seconds.
- Geographic rules and adaptive overrides are saved in Redis like limits.
- The Adaptive page also lists overrides of keys without traffic, so they can be removed.
- Address lists take ranges such as `10.0.0.0/8`, as the README always said.
- API keys: create, regenerate, disable and delete under `/admin/api-keys`, access log under `/admin/access-log`. Keys from `API_KEYS` still work.
- Load tests over HTTP under `/api/load-tests`: patterns, timeout, headers, algorithm, stop, saved setups. `/api/benchmark/run` is unchanged.
- Traffic history of 70 days, custom periods, exports and scheduled reports under `/api/analytics`.
- Limits can be imported from and exported to CSV, or added from a template.
- Limits and schedules changed while the server runs are saved in Redis: they survive a restart and reach every instance within 5 seconds. Saved limits win over `application.properties`.

### Releases
- A version tag now makes the GitHub release with the JAR, the clients and checksums. The scripts `build-release.sh` and `prepare-github-release.sh` are gone.
- The performance numbers in the documentation were not reproducible and are replaced by [measured ones](PERFORMANCE.md), with the script that measures them.

### Pipeline without external accounts
- Codecov and Snyk are gone, and with them their tokens. JaCoCo, Vitest, CodeQL, Trivy, Gitleaks and Dependabot take over. See [CI-CD.md](CI-CD.md).
- The dashboard has tests, strict types and type-aware linting. Coverage limits: 80% of lines and 70% of branches in the backend, 89% and 78% in the dashboard.
- Pull requests from forks are scanned too. The image is published by a job of its own, after all other checks.

### Logging
- The `production` profile logs JSON to the console, as documented. Before, it used the plain text format. Log collectors that parse the text need the new format.
- Text from a caller can no longer add a log entry of its own.

### Fixed in the pipeline
- Docker images are scanned before they are published. The scan failed before because of capital letters in the image name.
- The stress test really runs. A fixed setting in `pom.xml` replaced it with the basic load test.
- The performance baseline contains the measured numbers instead of fixed ones.
- SpotBugs and PMD pass again. Exceptions are listed with their reason in `spotbugs-exclude.xml` and `pmd-ruleset.xml`.

### Added
- Limits are shared between instances through Redis for all five algorithms. When Redis fails, each instance limits in its own memory and goes back to Redis once it recovers.
- Login page in the dashboard. Limit of 10 admin logins per minute and address.
- Default algorithm can be read and changed through `/api/ratelimit/config`.

### Changed
- Schedules now include their limits when read (`limits`, `fallbackLimits`, `transition`), so editing one in the dashboard keeps them. Updating a paused schedule no longer resumes it.
- New dashboard design: dark by default, page search with `Ctrl K`, works on phones. Traffic charts now show requests per second instead of running totals.
- Every number and button in the dashboard is backed by the server. Invented access logs, response times and analytics are gone.
- Upgraded to **Java 25**, **Spring Boot 4.2.1** and springdoc 3.3.1.
- Upgraded the dashboard to React 19, Vite 8, TypeScript 6, Tailwind 4, Recharts 3 and zod 4, and removed 20 unused packages.
- New logo.
- API documentation is off in the `production` profile.
- When several patterns match a key, the longest one wins.

### Fixed
- `/actuator/prometheus` copied the data of every key for each counter, and took seconds with many keys.
- A pattern such as `shop:*` did not match a key that itself contains a `*`.
- `/api/ratelimit/check` never used Redis: every instance allowed the full limit.
- Leaky bucket and composite limits in `/check` did not limit anything.
- Manual overrides and adaptive limits were shown but not enforced.
- Changing a limit gave every key its full quota back.
- The adaptive status and override endpoints always returned 400, and creating a geographic rule always returned 500.
- A geographic rule was charged twice or not enforced for pattern keys.
- Schedules with a lower priority replaced those with a higher one.
- A sudden spike raised its own baseline, so abuse detection never triggered.
- Memory grew with every new key in several caches and metrics.
- Prometheus counters were exported as gauges.
- Documented pattern properties such as `ratelimiter.patterns.user:*` never matched; they need brackets: `ratelimiter.patterns.[user\:*]`.
- A server kept trying the old address for up to 10 minutes when Redis came back with a new one.
- A new schedule or emergency limit took up to a minute to apply, now 5 seconds.
- Without Redis, Docker marked the running service as unhealthy and new Kubernetes pods did not start.
- Neither Kubernetes overlay could be built. `deploy.sh` ignored `IMAGE_TAG=...` after the environment name and deleted `/tmp/*.yaml`.
- Dashboard: "Update Defaults" reported success without saving.

## [1.4.0] - 2026-09-05

### Changed
- Upgraded the Spring Boot parent to **4.1.1** (from 4.1.0).
- Bumped security-relevant BOM overrides: Jackson 2.x to 2.22.2, Jackson 3.x to 3.2.2, Logback to 1.6.3, Netty to 4.2.17.Final, Tomcat to 11.0.25.
- Upgraded `springdoc-openapi-starter-webmvc-ui` to 3.1.0, `geoip2` to 5.2.0, and `gatling-charts-highcharts` to 3.15.1.
- Upgraded build plugins: `maven-compiler-plugin` (3.16.0), `jacoco-maven-plugin` (0.8.15), `spotbugs-maven-plugin` (4.10.4.0), `org.owasp:dependency-check-maven` (13.0.0), `scala-maven-plugin` (4.9.10), `gatling-maven-plugin` (4.21.11).

### Security
- Applied verified Snyk npm remediation for Maven build tooling and resolved remaining Snyk container and Kubernetes manifest findings.
- Resolved web dashboard npm audit findings, including newly-disclosed advisories in `browserslist`, `@humanfs/node`, and `postcss-selector-parser`.

### Fixed
- Stabilized Codecov project/patch status reporting.

## [1.3.2] - 2026-06-06

### Added
- Added centralized, configurable CORS settings via `ratelimiter.cors.*` properties and environment-variable binding.

### Changed
- Replaced duplicated controller-level CORS annotations with a single global CORS configuration.
- Updated README and deployment/configuration guides to document the new CORS settings and refreshed versioned release examples for `v1.3.2`.

### Fixed
- Sanitized API error responses so controller failures no longer expose raw exception messages to clients.
- Added focused tests to keep the new CORS configuration code fully covered in patch coverage checks.

## [1.3.1] - 2026-05-06

### Fixed
- Fixed token bucket refill accumulation so sustained traffic no longer loses partial refill progress under frequent checks.
- Fixed the dashboard backend health banner to work with minimal actuator health responses that only expose top-level status.
- Fixed load-testing request pacing so configured aggregate rate and duration better match the backend benchmark execution.
- Fixed dashboard recent activity so it shows a stable startup snapshot plus live delta updates instead of replaying cumulative key totals as fresh events.

### Changed
- Reworked load-testing reporting to surface throughput and request-count accuracy while marking latency metrics as unavailable until the backend benchmark endpoint provides them.
- Removed fabricated dashboard algorithm performance values when backend data is unavailable.
- Refreshed release preparation scripts and generated artifact metadata for the `v1.3.1` patch release.

## [1.3.0] - 2026-05-05

### Added
- **Adaptive Rate Limiting** with traffic analysis, anomaly detection, and automated limit adjustment.
- **Time-Based Dynamic Rate Limiting** with schedules, transitions, and dashboard management.
- **Expanded API Documentation** with Swagger/OpenAPI coverage, deployment guides, ADR updates, and multi-language examples.

### Changed
- Upgraded the backend platform to **Spring Boot 3.5.11** and **springdoc 2.8.15**.
- Upgraded dashboard and build dependencies, including security and lint maintenance across the React/Vite frontend.
- Updated container and CI Redis defaults to **Redis 8**, while keeping explicit Redis 7 compatibility smoke coverage in tests.
- Pinned Docker build and runtime images to **Eclipse Temurin 21.0.10_7** for reproducible builds.
- Refreshed release and deployment documentation to reflect current versions and runtime defaults.

### Fixed
- Cleared dashboard audit findings and lint errors without changing public routes or APIs.
- Fixed Redis test drift by consolidating Testcontainers setup and validating both Redis 8 default behavior and Redis 7 compatibility.
- Fixed Docker image validation tests so pinned Temurin 21 images are accepted by the pipeline.

### Technical
- Total tests now pass at **510** with no known failures on the release branch.
- Release artifacts now target **v1.3.0** across Maven, Kubernetes examples, and release preparation scripts.

## [1.2.0] - 2025-10-23

### Added
- **🎨 Interactive Web Dashboard**: Modern React-based monitoring and management interface
  - Real-time metrics visualization with 5-second polling
  - Live monitoring dashboard with system metrics, algorithm distribution, and activity feed
  - Load testing interface connected to backend `/api/benchmark/run` endpoint
  - Configuration management with CRUD operations for global, per-key, and pattern-based limits
  - API Keys management page with active keys tracking and admin controls
  - Analytics page with historical trends (demo/preview feature)
  - Interactive algorithm comparison tool with educational simulations
  - Built with React 18, TypeScript, Vite, Tailwind CSS, shadcn/ui
  - 6 comprehensive dashboard screenshots included in documentation
  
- **🚰 Leaky Bucket Algorithm**: New traffic shaping algorithm for constant output rates
  - Queue-based processing at constant rate with no bursts allowed
  - Ideal for downstream service protection and SLA compliance
  - Redis backend support with atomic Lua scripts
  - In-memory implementation for development
  - Comprehensive test coverage and benchmarking
  - Complete documentation with examples (cURL, Java, Python, Node.js, Go)
  - ADR-004 documenting design decisions and use cases
  
- **🔄 Composite Rate Limiting**: Multi-algorithm composition with configurable logic
  - Combine multiple algorithms (Token Bucket, Sliding Window, Fixed Window, Leaky Bucket)
  - 5 combination logic types: ALL_MUST_PASS, ANY_CAN_PASS, WEIGHTED_AVERAGE, HIERARCHICAL_AND, PRIORITY_BASED
  - Component-level results with detailed breakdown
  - Scope support (USER, TENANT, GLOBAL, API, BANDWIDTH)
  - Weight and priority-based evaluation
  - Enterprise use cases: SaaS platforms, financial systems, gaming, IoT
  - Complete examples and documentation
  - ADR-005 with architecture decision rationale
  
- **🌍 Geographic Rate Limiting**: Location-aware rate limiting with compliance zone support
  - Multi-CDN header support (CloudFlare, AWS CloudFront, Azure CDN)
  - Automatic compliance zone detection (GDPR, CCPA, PIPEDA)
  - Country and region-based rate limiting rules
  - REST API endpoints for geographic rule management
  - Fallback logic for unknown locations
  - Performance optimized with <2ms additional latency
  - Complete integration examples and documentation
  
- **CORS Support**: Global CORS configuration for web dashboard frontend
  - Support for localhost:3000, localhost:5173, 127.0.0.1, IPv6 origins
  - Comprehensive headers (Authorization, Content-Type, X-Requested-With)
  - All HTTP methods (GET, POST, PUT, DELETE, OPTIONS)
  - Credential support and preflight caching

### Changed
- **Enhanced Documentation**: 
  - Main README updated with web dashboard section and comprehensive screenshots
  - Dashboard README with backend integration architecture and feature status
  - All API examples updated with Composite and Geographic rate limiting
  - Complete screenshot gallery for all dashboard pages
  - Updated copilot instructions with 5-algorithm support
  
- **Code Modernization**:
  - Replaced wildcard imports with specific imports across all services and controllers
  - Modernized test mocking to use @TestConfiguration
  - Updated Redis connection API to modern Spring Data Redis patterns
  - Replaced deprecated Spring test assertion methods
  - Improved API parameter handling with comprehensive model tests
  - Locale-independent toString implementations
  
- **Configuration System**:
  - Enhanced configuration resolution for algorithm-specific settings
  - Support for composite algorithm configuration via REST API
  - Geographic rule configuration with priority-based matching
  - Pattern-based configuration for geographic rules

### Fixed
- **CI/CD Test Failures**:
  - Fixed Redis connection pool test for CI/CD environments
  - Fixed ConcurrentPerformanceTest.testEndurance test stability
  - Added missing CompositeRateLimiterService mock
  - Made geographic components conditional to fix test failures
  
- **Frontend Issues**:
  - Resolved CORS issues between frontend and backend
  - Synchronized frontend TypeScript models with backend DTOs
  - Fixed Configuration page data loading issue
  - Added missing proxy routes for /admin and /metrics endpoints
  - Removed unused mock data generators from Dashboard and LoadTesting pages
  
- **Code Quality**:
  - Improved test coverage for geographic rate limiting
  - Enhanced error handling and validation for algorithm configuration
  - Better memory cleanup for expired windows

### Documentation
- **Architecture Decision Records (ADRs)**:
  - ADR-004: Leaky Bucket Algorithm design and use cases
  - ADR-005: Composite Rate Limiting architecture
  - Updated ADR README with complete algorithm comparison
  
- **API Documentation**:
  - Complete API reference with 18 endpoints
  - Geographic rate limiting endpoints documentation
  - Composite rate limiting configuration examples
  - Web dashboard integration guide
  
- **Client Examples**:
  - Updated Java, Python, Node.js, Go, cURL examples
  - Leaky Bucket usage patterns
  - Composite rate limiting integration examples
  - Geographic rate limiting with CDN headers
  
- **Deployment Guides**:
  - Web dashboard deployment instructions
  - Docker Compose setup for full stack
  - Kubernetes manifests updates
  - Production configuration recommendations

### Technical
- Total commits: 46 since v1.1.0
- New Java classes: LeakyBucket.java, RedisLeakyBucket.java, CompositeRateLimiter.java, CompositeRateLimiterService.java, GeographicRateLimitingController.java
- New React components: 20+ dashboard components with TypeScript
- Test coverage: Maintained >85% with new algorithm tests
- Performance: Maintained 50,000+ RPS with <2ms P95 latency
- Memory efficiency: Leaky Bucket 50% less memory than Token Bucket

### Breaking Changes
None - all changes are backward compatible. Existing configurations continue to work with default Token Bucket algorithm.

### Migration Notes
- Web dashboard is optional - backend continues to function independently
- New algorithms require explicit configuration - defaults remain unchanged
- Geographic rate limiting is opt-in via header detection
- Composite rate limiting requires specific configuration with `compositeConfig`

## [1.1.0] - 2024-10-14

### Added
- **Fixed Window Counter Algorithm**: New memory-efficient rate limiting algorithm
  - 50% less memory usage compared to Token Bucket and Sliding Window
  - Predictable reset times with fixed interval boundaries
  - High-performance atomic operations
- Algorithm selection via configuration (`ratelimiter.algorithm` property)
- New Redis Lua script for atomic Fixed Window operations (`fixed-window.lua`)
- Enhanced API endpoint with algorithm parameter support
- Comprehensive test suite for Fixed Window algorithm
- Algorithm comparison and demonstration utilities
- Performance benchmarking for all three algorithms

### Changed
- Enhanced configuration resolution for algorithm-specific settings
- Updated API documentation with algorithm selection examples
- Improved error handling and validation for algorithm configuration
- Enhanced client examples with Fixed Window usage patterns

### Documentation
- **ADR-003**: Fixed Window Counter algorithm design document
- Updated performance comparisons and memory usage analysis
- Enhanced API documentation with algorithm examples
- Updated client integration guides (Java, Python, Node.js, Go, cURL)

### Technical
- `FixedWindow.java`: Local in-memory implementation
- `RedisFixedWindow.java`: Distributed Redis implementation
- Enhanced algorithm factory pattern for runtime selection
- Improved memory cleanup for expired windows
- Optimized Redis connection pooling

## [1.0.0] - 2024-10-01

### Added
- Initial release of SentinelFlow service
- **Token Bucket Algorithm**: Primary rate limiting algorithm with burst support
- **Sliding Window Algorithm**: Alternative algorithm for smooth rate limiting
- Redis backend for distributed rate limiting with atomic Lua scripts
- In-memory backend for development and testing
- RESTful API with 18 endpoints:
  - Rate limiting check endpoint (`/api/ratelimit/check`)
  - Configuration management (`/api/ratelimit/config/*`)
  - Admin operations (`/api/admin/*`)
  - Performance monitoring (`/api/performance/*`)
  - Benchmarking tools (`/api/benchmark/*`)
  - Health and metrics (`/actuator/*`)
- Configuration hierarchy: per-key > pattern-based > global defaults
- Comprehensive monitoring with Micrometer and Prometheus integration
- Docker support with multi-stage builds
- Kubernetes deployment manifests
- Extensive test suite (265+ tests) with Testcontainers integration

### Documentation
- **ADR-001**: Token Bucket algorithm selection rationale
- **ADR-002**: Redis distributed state management design
- Complete API documentation with Swagger/OpenAPI
- Client integration examples for multiple languages
- Performance and configuration guides
- Deployment and operations documentation

### Infrastructure
- Maven build system with Java 21 support
- CI/CD pipeline configuration
- Security scanning with OWASP dependency check
- Code coverage reporting with JaCoCo
- Multi-architecture Docker images (amd64, arm64)
- Production-ready logging and health checks

[1.3.1]: https://github.com/m4milaad/sentinelflow/compare/v1.3.0...v1.3.1
[1.3.2]: https://github.com/m4milaad/sentinelflow/compare/v1.3.1...v1.3.2
[1.3.0]: https://github.com/m4milaad/sentinelflow/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/m4milaad/sentinelflow/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/m4milaad/sentinelflow/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/m4milaad/sentinelflow/releases/tag/v1.0.0
