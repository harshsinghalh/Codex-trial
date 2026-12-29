#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Run only against a disposable broker. Requires Linux host networking for the image probe.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${GATEWAY_TEST_BROKER:?Set to a disposable Redpanda broker reachable on the host}"
: "${JNA_JAR:?Set JNA_JAR to the host JNA 5.17.0 jar}"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$PWD/target}"
scripts/reference.sh
scripts/check-overlay.sh
scripts/generate.sh
scripts/verify-kotlin.sh
(
    cd backend-mobile-gateway
    cargo fmt --all --check
    cargo clippy --locked --all-features --all-targets -- -D warnings
    cargo test --locked
    cargo test --locked --features redpanda-test
    cargo build --locked --release
)
python3 scripts/check-gateway.py
docker build -f backend-mobile-gateway/Dockerfile -t huly-mobile-gateway:verify .
work=$(mktemp -d)
container=huly-gateway-test-$$
topic=huly-image-test-$$
cleanup() {
    docker rm -f "$container" >/dev/null 2>&1 || true
    rm -rf -- "$work"
}
trap cleanup EXIT
# Generated test values are discarded with the container.
openssl rand -hex 32 >"$work/huly-secret"
openssl rand 32 >"$work/registry.key"
chmod 0444 "$work/"*
chmod 0755 "$work"
rpk topic create "$topic" -p 1 -r 1 -X brokers="$GATEWAY_TEST_BROKER"
trap 'cleanup; rpk topic delete "$topic" -X brokers="$GATEWAY_TEST_BROKER"' EXIT
docker run --detach --name "$container" --network host --read-only --cap-drop ALL \
    --security-opt no-new-privileges --tmpfs /var/lib/huly-mobile:uid=10001,gid=10001,mode=0700 \
    -v "$work:/run/huly-mobile:ro" -e GATEWAY_BIND=127.0.0.1:8877 \
    -e HULY_SECRET_FILE=/run/huly-mobile/huly-secret -e GATEWAY_KEY_FILE=/run/huly-mobile/registry.key \
    -e HULY_FRONT_URL=https://front.invalid -e HULY_TRANSACTOR_URL=wss://front.invalid/_transactor \
    -e KAFKA_BROKERS="$GATEWAY_TEST_BROKER" -e KAFKA_TOPIC="$topic" -e KAFKA_GROUP="$topic" \
    -e UNIFIEDPUSH_PREFIX=https://relay.invalid/push/ huly-mobile-gateway:verify
for _ in {1..30}; do
    if docker exec "$container" curl --noproxy '*' -fsS http://127.0.0.1:8877/healthz; then
        echo "Gateway image started as $(docker inspect --format '{{.Config.User}}' "$container")"
        test "$(docker inspect --format '{{.Config.User}}' "$container")" = 10001:10001
        exit 0
    fi
    sleep 1
done
docker logs "$container"
exit 1
