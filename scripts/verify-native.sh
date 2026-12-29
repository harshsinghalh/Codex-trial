#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scripts/verify-phase0.sh
cargo fmt --all --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
cargo test --workspace --all-features --locked
cargo run --locked -p huly-rpc --example reencode | node protocol-fixtures/generator/verify-wire.mjs
scripts/build-native.sh
scripts/verify-kotlin.sh
