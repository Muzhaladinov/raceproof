#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/classes build/test-classes
# Compile via the JDK module when the distribution omits the javac launcher.
compiler=(javac)
release=(--release 17)
if ! command -v javac >/dev/null; then
  compiler=(java -m jdk.compiler/com.sun.tools.javac.Main)
  release=(-source 17 -target 17) # slim local JRE lacks ct.sym; CI uses --release
fi
mapfile -d '' main < <(find src/main/java -name '*.java' -print0)
mapfile -d '' tests < <(find src/test/java -name '*.java' -print0)
"${compiler[@]}" "${release[@]}" -d build/classes "${main[@]}"
"${compiler[@]}" "${release[@]}" -cp build/classes -d build/test-classes "${tests[@]}"
java -ea -cp build/classes:build/test-classes io.github.raceproof.RaceProofTest
if command -v jar >/dev/null; then
    jar --create --file build/raceproof.jar -C build/classes .
else
    java -m jdk.jartool/sun.tools.jar.Main --create --file build/raceproof.jar -C build/classes .
fi
