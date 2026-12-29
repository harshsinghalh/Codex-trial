#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
build="${CARGO_TARGET_DIR:-$PWD/target}"
output="$PWD/target/android"
mkdir -p "$output"/{kotlin,host}
cargo build --locked -p huly-uniffi --features cli
config=core-rust/crates/huly-uniffi/uniffi.toml
sed 's/android = true/android = false/' "$config" >"$output/host/uniffi.toml"
for platform in kotlin host; do
  if [[ "$platform" == host ]]; then config="$output/host/uniffi.toml"; fi
  "$build/debug/generate-bindings" generate --library "$build/debug/libhuly_uniffi.so" --language kotlin --no-format --config "$config" --out-dir "$output/$platform"
done
