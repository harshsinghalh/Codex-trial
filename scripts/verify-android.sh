#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../android"
./gradlew :app:verifyNotificationProviders :app:assembleFossDebug :app:assemblePlayDebug :core:testDebugUnitTest detekt ktlintCheck
python3 ../scripts/android-report.py
