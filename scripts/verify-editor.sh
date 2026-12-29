#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
cargo fmt --all --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --locked --workspace
scripts/verify-kotlin.sh
scripts/verify-convergence.sh
scripts/verify-android.sh
python3 - <<'PY'
from pathlib import Path
from xml.etree import ElementTree as ET
expected = {"EditorUiTest":2,"TypingTest":1,"CommandsTest":2,"MarkupTest":2,
            "EditorVisualTest":6,"CommandInputTest":6,"EditorCommandTest":3,
            "HighlightCacheTest":2,"ReferenceUiTest":2,"ResourceTest":4,"TreeTest":3,"ExportTest":2,"PdfTest":1}
for path in Path('android').glob('*/*/build/test-results/testDebugUnitTest/TEST-*.xml'):
    test=ET.parse(path).getroot()
    key=test.get('name').split('.')[-1]
    if key in expected:
        assert int(test.get('tests'))>=expected.pop(key),key
        assert all(int(test.get(n))==0 for n in ('errors','failures','skipped')),key
assert not expected,expected
print('All required editor suites present and passing')
PY
