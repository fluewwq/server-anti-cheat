#!/bin/sh
set -eu

output_dir=target/behavior-tests
mkdir -p "$output_dir"
javac --release 21 -d "$output_dir" \
  src/main/java/dev/serveranticheat/BehaviorMetrics.java \
  src/main/java/dev/serveranticheat/PaperAntiXrayInstaller.java \
  src/test/java/dev/serveranticheat/BehaviorMetricsSelfTest.java \
  src/test/java/dev/serveranticheat/PaperAntiXraySelfTest.java
java -ea -cp "$output_dir" dev.serveranticheat.BehaviorMetricsSelfTest
java -ea -cp "$output_dir" dev.serveranticheat.PaperAntiXraySelfTest
printf '%s\n' "Behavior metric and Paper Anti-Xray installer tests passed."
