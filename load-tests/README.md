# Opira Load Tests (`:load-tests`)

This module provides high-throughput load, performance, and stress testing simulations for Opira backend services using the **Gatling Kotlin SDK** and the **Gatling Gradle Plugin**.

---

## 1. Architecture & Design

* **Runtime**: Gatling 3.17.0 with Kotlin DSL.
* **Module Type**: Dedicated standalone Gradle subproject (`:load-tests`) to avoid polluting production binaries.
* **Shared Ecosystem**: Shares models and serialization logic with `:shared` and domain modules.
* **Protocol Support**: High-performance asynchronous HTTP and WebSocket scenarios.
* **Observability**: Automatically attaches `X-Load-Test: true` headers to correlate simulated traffic with OpenTelemetry traces (in Grafana, see section 7).

---

## 2. Directory Structure

```
load-tests/
├── build.gradle.kts                # Gatling Gradle plugin configuration & dependencies
├── README.md                       # This documentation file
├── src/gatling/resources/
│   └── logback.xml                 # Console logging: warnings only, and how to print the requests
└── src/gatling/kotlin/org/opira/loadtest/
    ├── common/
    │   ├── config/
    │   │   └── LoadTestConfig.kt   # Base URLs, user counts, durations, and CLI overrides
    │   ├── protocols/
    │   │   └── HttpProtocols.kt    # Reusable HTTP & authenticated protocol builders
    │   └── assertions/
    │       └── SlaAssertions.kt    # Standardized SLA & threshold helpers
    │
    ├── book/                       # Book Domain
    │   ├── bookSearch/             # Public Book Search Sub-Domain
    │   │   ├── feed/
    │   │   │   └── BookSearchFeeders.kt          # Public search terms, pagination, source filters
    │   │   ├── scenarios/
    │   │   │   └── BookSearchScenarios.kt        # Public search journeys
    │   │   └── simulations/
    │   │       ├── BookSearchSmokeSimulation.kt  # Fast sanity check (1-5 VUs)
    │   │       ├── BookSearchLoadSimulation.kt   # Standard SLA ramp-up to peak load
    │   │       └── BookSearchStressSimulation.kt # Breakpoint & saturation profiling
    │   └── erroneousBookSearch/    # Erroneous Book Sub-Domain (Secured JWT Admin)
    │       ├── feed/
    │       │   └── ErroneousBookFeeders.kt         # Erroneous search queries
    │       ├── scenarios/
    │       │   └── ErroneousBookScenarios.kt       # Authenticated search & detail journeys
    │       └── simulations/
    │           ├── ErroneousBookSmokeSimulation.kt
    │           ├── ErroneousBookLoadSimulation.kt
    │           └── ErroneousBookStressSimulation.kt
    │
    └── user/                       # User Domain
        └── adminUserUpdate/        # Admin User Update Sub-Domain (Secured JWT Admin)
            ├── feed/
            │   └── AdminUserUpdateFeeders.kt       # Dynamic user IDs, unique emails & profile generators
            ├── scenarios/
            │   └── AdminUserUpdateScenarios.kt     # Authenticated search & PUT /admin/users/{userId} journeys
            └── simulations/
                ├── AdminUserUpdateSmokeSimulation.kt
                ├── AdminUserUpdateLoadSimulation.kt
                └── AdminUserUpdateStressSimulation.kt
```

---

## 3. How to Launch Load Tests

### The Book API to Test

The simulations call a running book API at `baseUrl` (default `http://localhost:8083`, see section 5):

* **The Docker stack** is the simplest: `docker compose up` (see the [main README](../README.md)) publishes the book API there, with its secrets and a demo administrator set.
* **On the host** (`./gradlew :book-api-app:run`), set the variables of section 4 of [`.env.example`](../.env.example) first: the API does not start without `SUPABASE_SIGNING_SECRET` and `SUPABASE_WEBHOOK_SECRET`.

The book search simulations send no token. The erroneous book and admin user update simulations send an administrator's token: pass one issued by the API's auth server with `-DadminToken=...`. Without it they send `accessToken` from `common-jvm`'s test fixtures, made for the module tests: its issuer is `https://test.supabase.co/auth/v1`, so the Docker stack, or any book API using a real auth server, answers `401`.

### Method A: Automated All-in-One Scripts (Recommended)

Convenience scripts are provided in the root `scripts/` folder. They automatically verify that the target backend is running (via `/api.json`), execute the chosen simulation suite, and generate Gatling HTML performance reports.

#### 1. Interactive Menu
Run without arguments to select a test suite interactively (`[1]` Book Search Suite, `[2]` Erroneous Book Search Suite, `[3]` Admin User Update Suite, `[4]` All Suites):

* **Windows (PowerShell)**:
  ```powershell
  .\scripts\run-load-test.ps1
  ```
* **macOS / Linux**:
  ```bash
  ./scripts/run-load-test.sh
  ```

#### 2. Direct CLI Execution (Headless / CI/CD)
Run a full domain suite (`search`, `erroneous`, `admin`, `all`) or a single fast test (`search-smoke`, `erroneous-smoke`, `admin-smoke`, etc.):

```powershell
# Windows (PowerShell)
.\scripts\run-load-test.ps1 search            # Runs full search suite (Smoke -> Load -> Stress)
.\scripts\run-load-test.ps1 erroneous         # Runs full erroneous suite (Smoke -> Load -> Stress)
.\scripts\run-load-test.ps1 admin             # Runs full admin user update suite (Smoke -> Load -> Stress)
.\scripts\run-load-test.ps1 all               # Runs all test suites sequentially
.\scripts\run-load-test.ps1 admin-smoke       # Fast single sanity check (2s)

# macOS / Linux
./scripts/run-load-test.sh search
./scripts/run-load-test.sh erroneous
./scripts/run-load-test.sh admin
./scripts/run-load-test.sh all
./scripts/run-load-test.sh admin-smoke
```

---

### Method B: Direct Gradle Execution

With the book API running (see above), you can trigger simulations directly via Gradle:

* **Public Book Search Simulations**:
  ```powershell
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.book.bookSearch.simulations.BookSearchSmokeSimulation
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.book.bookSearch.simulations.BookSearchLoadSimulation
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.book.bookSearch.simulations.BookSearchStressSimulation
  ```
* **Secured Erroneous Book Simulations (JWT Admin)**:
  ```powershell
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookSmokeSimulation
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookLoadSimulation
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.book.erroneousBookSearch.simulations.ErroneousBookStressSimulation
  ```
* **Secured Admin User Update Simulations (JWT Admin)**:
  ```powershell
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateSmokeSimulation
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation
  .\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateStressSimulation
  ```
* **Run All Simulations Sequentially**:
  ```powershell
  .\gradlew.bat :load-tests:gatlingRun --all
  ```

---

## 4. Simulation Profiles & SLA Assertions

| Simulation | Goal | Workload Profile | SLA / Thresholds |
| :--- | :--- | :--- | :--- |
| **`BookSearchSmokeSimulation`** | Public API sanity check | `atOnceUsers(1)` | • Success rate $> 99.0\%$<br>• $p_{95} < 2000\text{ms}$ (Cold-start margin) |
| **`BookSearchLoadSimulation`** | Peak load SLA verification | • Ramp over 10s (1 to 50 users/sec)<br>• Constant 50 users/sec for 60s | • Success rate $> 99.0\%$<br>• $p_{95} < 300\text{ms}$<br>• $p_{99} < 800\text{ms}$ |
| **`BookSearchStressSimulation`** | Saturation profiling | • Ramp over 10s (50 to 200 users/sec)<br>• Constant 200 users/sec for 60s | • Success rate $> 95.0\%$<br>• $p_{95} < 1000\text{ms}$ |
| **`ErroneousBookSmokeSimulation`** | Secured Admin API sanity check | `atOnceUsers(1)` with JWT Admin token | • Success rate $> 99.0\%$<br>• $p_{95} < 2000\text{ms}$ (Cold-start margin) |
| **`ErroneousBookLoadSimulation`** | Secured Admin API peak load | • Ramp over 10s (1 to 50 users/sec)<br>• Constant 50 users/sec for 60s | • Success rate $> 99.0\%$<br>• $p_{95} < 500\text{ms}$<br>• $p_{99} < 1200\text{ms}$ |
| **`ErroneousBookStressSimulation`** | Secured Admin API breakpoint test | • Ramp over 10s (50 to 200 users/sec)<br>• Constant 200 users/sec for 60s | • Success rate $> 95.0\%$<br>• $p_{95} < 2500\text{ms}$ |
| **`AdminUserUpdateSmokeSimulation`** | Secured Admin Update sanity check | `atOnceUsers(1)` with JWT Admin token | • Success rate $> 99.0\%$<br>• $p_{95} < 2000\text{ms}$ (Cold-start margin) |
| **`AdminUserUpdateLoadSimulation`** | Secured Admin Update write throughput | • Ramp over 10s (1 to 10 users/sec)<br>• Constant 10 users/sec for 60s | • Success rate $> 99.0\%$<br>• $p_{95} < 500\text{ms}$<br>• $p_{99} < 1500\text{ms}$ |
| **`AdminUserUpdateStressSimulation`** | Secured Admin Update concurrency saturation | • Ramp over 10s (10 to 40 users/sec)<br>• Constant 40 users/sec for 60s | • Success rate $> 95.0\%$<br>• $p_{95} < 2500\text{ms}$ |

---

## 5. Runtime Configuration & Overrides

All simulation parameters can be customized dynamically using Java system properties (`-Dproperty=value`):

| System Property | Description | Default Value | Example Usage |
| :--- | :--- | :--- | :--- |
| `baseUrl` | Target API base URL | `http://localhost:8083` | `-DbaseUrl=https://staging.opira.com` |
| `adminToken` | Custom JWT Bearer token for secured routes | Pre-signed `accessToken` (refused by a real auth server, see section 3) | `-DadminToken=eyJhbGciOi...` |
| `smokeUsers` | Virtual users for smoke test | `1` | `-DsmokeUsers=5` |
| `loadUsers` | Public API concurrent users/sec for load test | `50` | `-DloadUsers=100` |
| `stressUsers` | Public API peak concurrent users/sec for stress test | `200` | `-DstressUsers=500` |
| `adminLoadUsers` | Admin API concurrent users/sec for load test | `10` | `-DadminLoadUsers=25` |
| `adminStressUsers` | Admin API peak concurrent users/sec for stress test | `40` | `-DadminStressUsers=100` |
| `rampSeconds` | User rate ramp-up duration | `10` | `-DrampSeconds=30` |
| `durationSeconds` | Sustained load duration | `60` | `-DdurationSeconds=180` |
| `stressDurationSeconds`| Stress test duration | `60` | `-DstressDurationSeconds=120` |

**Example**:
```powershell
.\gradlew.bat :load-tests:gatlingRun --simulation=org.opira.loadtest.user.adminUserUpdate.simulations.AdminUserUpdateLoadSimulation -DbaseUrl=http://localhost:8083 -DadminLoadUsers=20 -DdurationSeconds=120
```

---

## 6. HTML Reports & Results

After each run, Gatling automatically generates an interactive HTML performance report at:

```
load-tests/build/reports/gatling/<simulation-timestamp>/index.html
```

The report includes:
* Detailed response time distribution ($p_{50}$, $p_{75}$, $p_{95}$, $p_{99}$, min, max).
* Requests per second and throughput over time.
* Response status code distribution (200 OK vs 4xx/5xx errors).
* Per-request breakdown (`Search Books` vs `Get Book Details`).

---

## 7. Monitoring with Grafana & OpenTelemetry

During load testing, all requests include the `X-Load-Test: true` header. You can correlate test results with live backend metrics in Grafana:

1. Start the stack with its observability extra: `docker compose -f docker-compose.yml -f docker-compose.observability.yml up` (details in the header of [`docker-compose.observability.yml`](../docker-compose.observability.yml)), then open Grafana at http://localhost:3000.
2. In *Explore* > Tempo, query `{ span.http.request.header.x-load-test = "true" }` (the header only appears as a span attribute when the agent is configured to capture it with `OTEL_INSTRUMENTATION_HTTP_SERVER_CAPTURE_REQUEST_HEADERS=x-load-test`; otherwise filter by the time of the run).
3. Open the **RED Metrics** and **JVM Overview** dashboards for request rate, errors, duration, GC pauses and memory, and [`docker/observability/dashboards/opira.json`](../docker/observability/dashboards/opira.json) (*Opira: collections and external services*) for outbound calls and the database pool.

Any other OTLP backend works as well: point `-Dotel.exporter.otlp.endpoint` at it.
