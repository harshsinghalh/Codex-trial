#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
scripts/reference.sh
cd protocol-fixtures/generator
if [[ ! -d node_modules ]]; then npm ci --ignore-scripts --no-fund --no-audit; fi
node --experimental-strip-types generate_fixtures.ts
node --experimental-strip-types generate_fixtures.ts
