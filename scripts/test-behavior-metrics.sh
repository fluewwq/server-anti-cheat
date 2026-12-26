#!/bin/sh
set -eu

output_dir=target/behavior-tests
mkdir -p "$output_dir"
javac --release 21 -d "$output_dir" \
  src/main/java/dev/serveranticheat/BehaviorMetrics.java \
  src/main/java/dev/serveranticheat/OreMiningMetrics.java \
  src/main/java/dev/serveranticheat/PaperAntiXrayInstaller.java \
  src/test/java/dev/serveranticheat/BehaviorMetricsSelfTest.java \
  src/test/java/dev/serveranticheat/PaperAntiXraySelfTest.java \
  src/test/java/dev/serveranticheat/OreMiningMetricsSelfTest.java
java -ea -cp "$output_dir" dev.serveranticheat.BehaviorMetricsSelfTest
java -ea -cp "$output_dir" dev.serveranticheat.PaperAntiXraySelfTest
java -ea -cp "$output_dir" dev.serveranticheat.OreMiningMetricsSelfTest
printf '%s\n' "Behavior, Anti-Xray installer, and ore-mining tests passed."
