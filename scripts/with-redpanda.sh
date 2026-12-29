#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# The broker is local to this command and advertises only the loopback listener.
set -euo pipefail
(( $# > 0 )) || { echo "Supply a verification command" >&2; exit 2; }
export GATEWAY_TEST_BROKER=127.0.0.1:19092
work=$(mktemp -d)
broker=
cleanup() {
    if [[ -n $broker ]]; then docker rm -f "$broker" >/dev/null || true; fi
    rm -rf -- "$work"
}
trap cleanup EXIT
broker=$(docker run -d -p 127.0.0.1:19092:19092 \
    docker.redpanda.com/redpandadata/redpanda:v24.3.6 redpanda start \
    --mode dev-container --smp 1 --memory 768M --reserve-memory 0M \
    --kafka-addr 0.0.0.0:19092 --advertise-kafka-addr "$GATEWAY_TEST_BROKER")
docker cp -L "$broker:/opt/redpanda/libexec/rpk" "$work/rpk"
export PATH="$work:$PATH"
for _ in {1..60}; do
    if "$work/rpk" cluster info -X brokers="$GATEWAY_TEST_BROKER"; then
        "$@"
        exit 0
    fi
    sleep 1
done
docker logs "$broker"
exit 1
