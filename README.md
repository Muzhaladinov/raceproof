# RaceProof

**Verify business invariants under concurrent requests, not just HTTP response codes.**

RaceProof is a small, dependency-free Java test library for backend teams. It
runs a bounded group of operations behind a shared start gate, records the
outcome of every worker, and lets a test verify the effects that actually
matter: one ledger entry after repeated payment attempts, a single booking
for a slot, or the expected authorization result for each tenant.

## Why it exists

A backend returning eight HTTP 200 responses to eight retries may still have
created eight payments. Conversely, seven conflict responses and one successful
booking can be exactly correct. Neither HTTP success rate nor latency is a
business invariant. RaceProof is a small building block for integration tests
that inspect persistent state after a burst.

It is not a load-testing tool, a vulnerability scanner, a scheduler, or a
replacement for JUnit, Testcontainers, k6 or a production monitoring system.

## Quick start

Requires a JDK 17+ and Bash for the standalone build. No application secrets,
external services, or dependency downloads are needed by the test script.

```sh
git clone https://github.com/Muzhaladinov/raceproof.git
cd raceproof
bash scripts/test.sh
```

The script compiles the library, runs the regression tests (including local
HTTP server fixtures), and produces `build/raceproof.jar`. A standard Maven
build is also defined: `mvn test package` (requires Maven and normal plugin
resolution). This project is currently an early release; it is not yet
published to Maven Central.

## Use it in an integration test

Use RaceProof inside a test method, for example in a Spring Boot integration
test with an isolated test database and a locally started HTTP server.

```java
import io.github.raceproof.Race;
import io.github.raceproof.Invariant;
import java.time.Duration;

var result = Race.run(8, Duration.ofSeconds(10), worker -> {
    // Every worker sends the same logical request (same idempotency key).
    return postPayment("integration-test-order-123");
});
result.requireCount(8, status -> status == 200, "acknowledgements");
Invariant.equal(result, "ledger rows after retry", 1L,
    () -> ledgerRepository.countByOperationId("integration-test-order-123"));
```

The example assumes your test defines `postPayment` and a repository query.
Use fresh operation identifiers per test. If the application intentionally
reports replayed requests with a different status, adapt the status predicate
to its contract while still asserting the effect.

A runnable demonstration of the actual HTTP calls is in
[`RaceProofTest.java`](src/test/java/io/github/raceproof/RaceProofTest.java).
It uses a loopback HTTP server and an in-memory ledger, no real payments.

| Controlled demonstration | Requests returning 200 | Synthetic ledger entries |
| --- | ---: | ---: |
| Broken check-then-act implementation | 8 | 8 |
| Atomic deduplication fixture | 8 | 1 |

The bad fixture deliberately coordinates stale reads with a server-side
barrier, making the failure reproducible. This is **not** a production
benchmark, a claim about another application, or evidence of external adoption.

## PostgreSQL integration example

`examples/postgres/PostgresExample.java` demonstrates the same checks against
PostgreSQL, including a reproducible stale-read race, database-enforced
idempotency, unique booking slots and exact tenant-query results. All tables are
created in a random, disposable schema in a dedicated local database named
`raceproof_test`. The GitHub Actions workflow runs it against PostgreSQL 16.

For a local run, start PostgreSQL 16 with a dedicated database and test user
both named `raceproof_test` on `127.0.0.1:5432`. Set the password using
`RACEPROOF_PG_PASSWORD` and run `bash scripts/postgres-test.sh` (JDK 17+, Maven).
This script uses a sample-only JDBC dependency; the core library remains
dependency-free. It does not connect to production.

## JUnit 5 integration

The optional [JUnit 5 adapter](integrations/junit5/README.md) reports assertion
failures by worker index and checks completion before inspecting results.
It works alongside JUnit Jupiter's repeated tests, while the core library
remains dependency-free. Build the adapter locally with Maven:

```sh
mvn clean install
mvn -f integrations/junit5/pom.xml clean install
```

## Patterns

- **Double-booking:** race calls for a fresh slot, expect one accepted request
  and the documented conflict responses, then query the actual booking count.
- **Tenant isolation:** choose the identity per worker index; assert status and
  returned owner/records per result, not merely the totals.
- **Duplicate side effects:** assert single durable record or outbox row after
  retries, and check the amount and operation ID if relevant.
- **Atomic state changes:** race updates to the same aggregate; verify
  successful and rejected statuses, audit history and final version.

## API overview

- `Race.run(workers, timeout, operation)` runs 1–64 workers, with a common
  readiness/execution deadline and no implicit retries.
- `RaceResult.outcomes()` returns an immutable list in worker-index order.
  Successful values may be null; errors retain the exception for diagnosis.
- `requireCompleted()` rejects timeouts and worker exceptions.
- `requireCount(expected, predicate, label)` classifies completed values.
- `Invariant.equal(result, label, expected, supplier)` checks durable state
  only after a fully completed run.
- `startSpread()` exposes observed scheduling skew, not guaranteed simultaneous
  execution. `summary()` reports outcome counts without printing payloads.

### Boundaries & safety

Test only systems you own or have permission to test. Use loopback or isolated
staging services, synthetic users, test payment adapters, disposable databases,
and no production credentials. RaceProof cannot guarantee the order in which
a remote server processes requests. If a worker ignores thread interruption,
its operation can continue after cancellation; discard the fixture after a
timeout. The library never claims that an incomplete race proves an invariant.
Use several repeated runs for probabilistic races, or explicit barriers in
controlled reproduction fixtures.

## Roadmap

- Spring Boot/Testcontainers adapter with application-facing fixture lifecycle.
- Expand JUnit 5 fixture lifecycle support beyond the current assertion adapter.
- Machine-readable reporting for CI.
- Feedback from other Java projects before making a stable release.

Issues and pull requests are welcome. Please provide minimal reproductions and
synthetic data. See [CONTRIBUTING](CONTRIBUTING.md) and [SECURITY](SECURITY.md).

Licensed under Apache-2.0.
