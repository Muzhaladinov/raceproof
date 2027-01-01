#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${RACEPROOF_PG_PASSWORD:?Provide password for the dedicated loopback raceproof_test database}"
bash scripts/test.sh
mvn -B -q -f examples/postgres/pom.xml dependency:copy-dependencies
mkdir -p build/postgres
javac --release 17 -cp build/raceproof.jar -d build/postgres examples/postgres/PostgresExample.java
java -cp 'build/raceproof.jar:build/postgres:examples/postgres/target/dependency/*' PostgresExample
