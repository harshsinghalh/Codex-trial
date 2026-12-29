#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
cargo build --locked -p huly-crdt --example editor_peer
node protocol-fixtures/generator/convergence.mjs "${CARGO_TARGET_DIR:-$PWD/target}/debug/examples/editor_peer"
node protocol-fixtures/generator/editor-commands.mjs "${CARGO_TARGET_DIR:-$PWD/target}/debug/examples/editor_peer"
