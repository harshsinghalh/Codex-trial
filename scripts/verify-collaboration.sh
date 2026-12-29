#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
cargo test --locked -p huly-core --test proptest
cargo test --locked -p huly-storage --test group_commit
cargo test --locked -p huly-storage --test windows
cargo test --locked -p huly-uniffi --test bridge
(cd android && ./gradlew :app:processFossDebugMainManifest :app:processPlayDebugMainManifest -PhulyAppLinkHost=links.invalid)
python3 scripts/verify-links.py links.invalid
scripts/verify-android.sh
python3 scripts/verify-links.py
python3 - <<'PY'
from pathlib import Path
from struct import unpack
from xml.etree import ElementTree as ET
required = {"TrackerTest": 8, "MessageTest": 6, "PaletteTest": 2, "PaletteSearchTest": 10, "PaletteVisualTest": 6, "PaletteGestureTest": 3, "InboxTest": 3, "InboxAlertTest": 4, "InboxDisplayTest": 3, "InboxRepliesTest": 3, "ConflictReviewTest": 2, "WorkspaceLinkTest": 4, "CollaborationTest": 4, "SyncConflictTest": 3, "ReadCursorTest": 3}
required.update({"IssueLinksTest": 3, "IssueReferenceTest": 4, "TrackerViewTest": 8, "TrackerViewScreenTest": 7, "TriageTest": 4})
required.update({"InspectorTest": 5, "ShareRequestTest": 8, "OfflineFilesTest": 7, "HomeIntegrationTest": 6, "CalendarTest": 15, "CalendarScreenTest": 2, "CalendarIntegrationTest": 7, "ServerFormTest": 1, "PrivateServerTest": 2, "PlannerTest": 6, "PlannerScreenTest": 1})
required.update({"FocusBookTest": 7, "FocusServiceTest": 3, "TimerPanelTest": 3})
required.update({"ContactsTest": 6, "DirectTest": 3})
required.update({"PdfAttachmentTest": 3, "RecruitmentTest": 7})
required.update({"TimeOffTest": 8, "DelegationTest": 6, "MemberSessionTest": 2})
required.update({"OfficePresenceTest": 2, "OfficeTest": 4, "OfficeReferenceTest": 2, "OfficeRequestTest": 5, "CallPolicyTest": 8, "AudioRouteTest": 3})
required.update({"WorkspaceUpdatesTest": 8, "WorkspaceRequestTest": 5, "AccessUiTest": 7, "AccountPaneTest": 3, "AuthVisualTest": 6})
required.update({"EditorVisualTest": 6, "HighlightCacheTest": 2, "ReferenceUiTest": 2, "CommandInputTest": 6, "ResourceTest": 4, "EditorCommandTest": 3})
required.update({"EditorPhotoTest": 8, "DeviceImageFlowTest": 3, "ReviewPhotoTest": 3})
profiles = {
    "oledPhone": ("oled", 360, 800),
    "lightPhone": ("light", 360, 800),
    "accessiblePhone": ("large", 360, 800),
    "arabicPhone": ("rtl", 360, 800),
    "unfolded": ("fold", 840, 840),
    "expanded": ("expanded", 1280, 800),
}
def verify_image(path, width, height):
    with path.open("rb") as png:
        header = png.read(24)
    assert header[:8] == b"\x89PNG\r\n\x1a\n" and header[12:16] == b"IHDR", path
    assert unpack(">II", header[16:24]) == (width, height), path


for filename, width, height in profiles.values():
    verify_image(Path(f"android/feature/command/src/test/screenshots/{filename}.png"), width, height)
    verify_image(Path(f"android/core/editor/src/test/screenshots/{filename}.png"), width, height)
    for screen in ("server", "profiles", "login", "otp", "workspaces"):
        verify_image(Path(f"android/feature/auth/src/test/screenshots/{filename}-{screen}.png"), width, height)
for path in Path("android").glob("*/*/build/test-results/testDebugUnitTest/TEST-*.xml"):
    suite = ET.parse(path).getroot()
    key = suite.get("name").split(".")[-1]
    if key in required:
        assert int(suite.get("tests")) >= required.pop(key), key
        assert all(int(suite.get(k)) == 0 for k in ("skipped","failures","errors")), key
        if key in {"PaletteVisualTest", "AuthVisualTest", "EditorVisualTest"}:
            cases = {case.get("name") for case in suite.findall("testcase")}
            assert profiles.keys() <= cases, profiles.keys() - cases
        print(key, suite.get("tests"), "passed")
assert not required, required
PY
