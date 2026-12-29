#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
(cd android && ./gradlew --console=plain -I ../scripts/inventory.gradle :app:releaseInventory)
python3 scripts/build-inventory.py --require-declarations
for label in huly-foss huly-play huly-mobile-gateway; do
    file="$label.cdx.json"
    python3 scripts/validate-inventory.py "target/inventory/$file"
    cmp "target/inventory/$file" "verification/components/$file"
done
