#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Uses only disposable encrypted test data. No Git history is required.
set -euo pipefail
cd "$(dirname "$0")/.."
# Schema 2 source at 8e846477e1051f8d4c5291dc705e3119697ab212.
baseline=stress-tests/fixtures/schema2-source.tar.gz
printf '%s  %s\n' 883aceaa7c540fc25af9cc7041f5f5e61eb3040ac4e564dd92b423eb387ea4b2 "$baseline" | sha256sum -c -
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
export CARGO_TARGET_DIR="${UPGRADE_TARGET_DIR:-$PWD/target/upgrade}"
fixture=core-rust/crates/huly-storage/examples/support/mod.rs
for label in previous current; do
    root="$work/$label"
    mkdir "$root"
    if [[ $label == previous ]]; then
        tar -xzf "$baseline" --no-same-owner -C "$root"
    else
        cp -R Cargo.toml Cargo.lock core-rust "$root/"
    fi
    examples="$root/core-rust/crates/huly-storage/examples"
    mkdir -p "$examples/support"
    cp "$fixture" "$examples/support/mod.rs"
    cp stress-tests/upgrade.rs "$examples/upgrade.rs"
    touch "$root/core-rust/crates/huly-storage/src/lib.rs"
    cargo build --locked --release --manifest-path "$root/Cargo.toml" -p huly-storage --example upgrade
    cp "$CARGO_TARGET_DIR/release/examples/upgrade" "$work/$label-run"
done
"$work/previous-run" seed "$work/workspace"
"$work/current-run" upgrade "$work/workspace"
"$work/previous-run" downgrade "$work/workspace"
"$work/current-run" verify "$work/workspace"
