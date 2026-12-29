#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JNA_JAR:?set JNA_JAR to jna-5.17.0.jar}"
build="${CARGO_TARGET_DIR:-$PWD/target}"
work=target/android/host
kotlinc -Werror -jvm-target 17 -classpath "$JNA_JAR" "$work/io/huly/android/nativebridge/huly_uniffi.kt" scripts/HostCheck.kt -include-runtime -d "$work/check.jar"
java -Djna.library.path="$build/debug" -cp "$work/check.jar:$JNA_JAR" HostCheckKt
