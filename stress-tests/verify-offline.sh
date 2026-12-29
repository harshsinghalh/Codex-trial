#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
root=$PWD
cargo build --locked -p huly-uniffi --example offline_replay
target=$(realpath "${CARGO_TARGET_DIR:-target}")
mkdir -p "$target/stress"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cd "$work"
openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 1 -subj /CN=OfflineTestCA -addext basicConstraints=critical,CA:TRUE -keyout ca.key -out ca.pem
openssl req -new -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=localhost -keyout leaf.key -out leaf.csr
printf 'subjectAltName=IP:127.0.0.1\nbasicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\n' > extensions
openssl x509 -req -in leaf.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 1 -extfile extensions -out leaf.pem
python3 "$root/stress-tests/offline_peer.py" "$target/debug/examples/offline_replay" | tee "$target/stress/offline-replay.jsonl"
