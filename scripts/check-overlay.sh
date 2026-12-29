#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
export MOBILE_SOURCE="$PWD" MOBILE_SECRETS=/nonexistent/huly-integration-only
export HULY_FRONT_URL=https://front.invalid HULY_TRANSACTOR_URL=wss://front.invalid/_transactor
export UNIFIEDPUSH_PREFIX=https://distributor.invalid/push/
export CR_DB_URL=postgresql://cockroach:26257/huly DESKTOP_CHANNEL=stable
export KAFKA_BROKERS=redpanda:9092 KAFKA_TOPIC=tx MOBILE_PORT=8877 HULY_VERSION=v0.7.426
docker compose --env-file ref/huly-selfhost/example-huly.conf -p huly-test \
    -f ref/huly-selfhost/compose.yml -f docker-compose.mobile-overlay.yml config --format json |
python3 -c '
import json,os,sys
cfg=json.load(sys.stdin)
service=cfg["services"]["mobile-gateway"]
assert service["build"]["context"] == os.getcwd()
assert service["read_only"] and "ALL" in service["cap_drop"]
assert service["ports"][0]["host_ip"] == "127.0.0.1"
assert service["ports"][0]["target"] == 8877
assert service["environment"]["KAFKA_BROKERS"] == "redpanda:9092"
assert service["environment"]["KAFKA_TOPIC"] == "tx"
assert service["depends_on"]["redpanda"]["condition"] == "service_healthy"
assert "huly_net" in service["networks"] and "huly_net" in cfg["services"]["redpanda"]["networks"]
mounts={v["target"]:v for v in service["volumes"]}
assert mounts["/run/huly-mobile"]["read_only"]
assert mounts["/var/lib/huly-mobile"]["type"] == "volume"
print("Self-host overlay merged and validated")
'
