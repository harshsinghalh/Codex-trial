#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
scripts/reference.sh
gen=protocol-fixtures/generator
if [[ ! -d "$gen/node_modules" ]]; then (cd "$gen" && npm ci --ignore-scripts --no-fund --no-audit); fi
expected=$(mktemp)
trap 'rm -f "$expected"' EXIT
node "$gen/calendar-reference.mjs" "$PWD/ref/platform" "$expected"
cmp "$expected" android/feature/calendar-time/src/test/resources/reference.json
node "$gen/hr-reference.mjs" "$PWD/ref/platform" "$expected"
cmp "$expected" android/feature/crm-hr/src/test/resources/hr-dates.json
node "$gen/love-reference.mjs" "$PWD/ref/platform" "$expected"
cmp "$expected" android/feature/love/src/test/resources/love.json
node "$gen/tracker-reference.mjs" "$PWD/ref/platform" "$expected"
cmp "$expected" android/feature/tracker/src/test/resources/tracker.json
node "$gen/verify-ranks.cjs" | cargo run --locked -p huly-core --example check_ranks
