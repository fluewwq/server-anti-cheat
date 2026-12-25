#!/bin/sh
set -eu

output_dir=target/behavior-tests
mkdir -p "$output_dir"
javac --release 21 -d "$output_dir" \
  src/main/java/dev/serveranticheat/BehaviorMetrics.java \
  src/test/java/dev/serveranticheat/BehaviorMetricsSelfTest.java
java -ea -cp "$output_dir" dev.serveranticheat.BehaviorMetricsSelfTest
printf '%s\n' "Behavior metric tests passed."
