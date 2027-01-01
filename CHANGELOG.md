# Changelog

## Unreleased

- Optional JUnit 5 adapter with completion, count and per-worker assertions.
- Aggregated assertion reporting and isolated repeated booking tests.

## 0.1.0 (initial development release)

- Bounded start-gated operations with one observation per worker and a shared deadline.
- Completion, response-count, and durable-state assertions.
- Diagnostic outcome and scheduling-skew metadata.
- Synthetic HTTP retry and identity fixtures.
- PostgreSQL fixture with actual SQL-side invariants and a CI service.
