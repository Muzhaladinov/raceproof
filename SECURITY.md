# Security

RaceProof is intended for authorized test environments only. It starts no
external requests itself; the application under test is supplied by the caller.
Only the synthetic loopback test fixture in the test suite opens a listener.

Do not post secrets, customer records, or details about an unpatched
third-party application. For a flaw in RaceProof itself, use GitHub's private
vulnerability reporting if enabled; otherwise request a private contact route
from the maintainer without disclosing exploit details publicly.

The current 0.1 development line is the only supported version. Do not rely on
the harness as an access-control boundary.
