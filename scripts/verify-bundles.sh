#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/../android"
python3 ../scripts/test-release-payload.py
"${GRADLE_EXEC:-./gradlew}" --no-daemon --console=plain --max-workers="${HULY_GRADLE_WORKERS:-2}" \
    -I ../scripts/validate-bundles.gradle validateFossReleaseBundle validatePlayReleaseBundle
python3 ../scripts/verify-release-payload.py --bundles
