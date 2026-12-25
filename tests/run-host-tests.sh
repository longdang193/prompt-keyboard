#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JSON_JAR:?Set JSON_JAR to the org.json JVM implementation (e.g. json-20240303.jar)}"
mkdir -p build/host-tests
sources=(app/src/main/java/io/promptkeyboard/Core.java app/src/main/java/io/promptkeyboard/Appearance.java app/src/main/java/io/promptkeyboard/ReleaseUpdate.java app/src/main/java/io/promptkeyboard/SnippetCatalog.java app/src/main/java/io/promptkeyboard/AiClient.java app/src/main/java/io/promptkeyboard/RequestFlow.java app/src/main/java/io/promptkeyboard/ReplaceFlow.java tests/PrototypeTests.java tests/ReplaceFlowTests.java)
if [[ -n "${ECJ_JAR:-}" ]]; then
 java -jar "$ECJ_JAR" -11 -proc:none -classpath "$JSON_JAR" -d build/host-tests "${sources[@]}"
else
 javac --release 11 -cp "$JSON_JAR" -d build/host-tests "${sources[@]}"
fi
java -cp "build/host-tests:$JSON_JAR" io.promptkeyboard.PrototypeTests
java -cp "build/host-tests:$JSON_JAR" io.promptkeyboard.ReplaceFlowTests
