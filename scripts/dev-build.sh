#!/usr/bin/env bash
# Build and test WITHOUT Maven, using the Ubuntu packages:
#   sudo apt install openjdk-17-jdk antlr4 junit5 libantlr4-runtime-java
# Usage: scripts/dev-build.sh [test|run|all]     (run from the project root)
set -euo pipefail
J=/usr/share/java
ANTLR_RT=$J/antlr4-runtime.jar
TCP=$J/junit-jupiter-api.jar:$J/junit-jupiter-engine.jar:$J/junit-jupiter-params.jar:$J/junit-platform-commons.jar:$J/junit-platform-engine.jar:$J/junit-platform-launcher.jar:$J/opentest4j.jar:$J/apiguardian-api.jar
mode="${1:-all}"
rm -rf build && mkdir -p build/gen build/classes build/test-classes
GRAMMAR=src/main/antlr4/traffic/dsl/gen/TrafficPolicy.g4
if [[ -f "$GRAMMAR" ]]; then
  antlr4 -visitor -no-listener -package traffic.dsl.gen -Xexact-output-dir -o build/gen/traffic/dsl/gen "$GRAMMAR"
fi
javac -d build/classes -cp "$ANTLR_RT" $(find build/gen src/main/java -name '*.java')
if [[ "$mode" == "test" || "$mode" == "all" ]]; then
  javac -d build/test-classes -cp "build/classes:$ANTLR_RT:$TCP" $(find src/test/java -name '*.java')
  java -ea -jar $J/junit-platform-console-standalone.jar \
       -cp "build/classes:build/test-classes:$ANTLR_RT:$TCP" --scan-classpath build/test-classes \
       --disable-banner --details=summary --disable-ansi-colors
fi
if [[ "$mode" == "run" || "$mode" == "all" ]]; then
  java -ea -cp "build/classes:$ANTLR_RT" traffic.engine.Main rules/traffic.rules scenarios/demo.csv
fi
