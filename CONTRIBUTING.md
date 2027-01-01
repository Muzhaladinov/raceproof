# Contributing

- Open an issue with the backend invariant you need to assert, an expected
  outcome, and a minimal reproducible test. Never include customer data,
  credentials, private endpoints or production logs.
- Keep runtime dependencies at zero unless a compelling case is discussed.
- Add a regression case to the standalone suite for behavior changes.
- Run `bash scripts/test.sh` on JDK 17+ before opening a pull request.
- Document timeouts, cancellation semantics and limitations; avoid promises
  about simultaneous processing or production performance.
- By submitting a contribution under your own rights, you agree to license it
  under the repository's Apache-2.0 license.
