# SPDX-License-Identifier: EPL-2.0
"""Check defined DEX classes, ignoring references to optional packages in unrelated code."""
import re
from struct import unpack_from

from device_checks import SUITES


GATEWAY_PROBE = b"io/huly/android/core/enginebridge/GatewayProbe"
SCREENSHOT_TOOL = b"com/github/takahirom/roborazzi/"


# Keep this list in sync with the instrumentation runtime. Check definitions, never string references.
DEVICE_CLASSES = frozenset(
    case.split("#", 1)[0].replace(".", "/").encode()
    for _, _, cases in SUITES.values() for case in cases
)
ACCESSIBILITY_PACKAGES = (
    b"androidx/test/espresso/accessibility/",
    b"androidx/compose/ui/test/junit4/accessibility/",
    b"com/google/android/apps/common/testing/accessibility/framework/",
)
ACCESSIBILITY_CLASSES = frozenset((
    ACCESSIBILITY_PACKAGES[0] + b"AccessibilityChecks",
    ACCESSIBILITY_PACKAGES[1] + b"AndroidComposeTestRuleExt_androidKt",
    ACCESSIBILITY_PACKAGES[2] + b"integrations/espresso/AccessibilityValidator",
))


def test_only(name):
    owner = name.split(b"$", 1)[0]
    return (owner == GATEWAY_PROBE or owner in DEVICE_CLASSES
            or name.startswith((SCREENSHOT_TOOL, b"io/huly/android/performance/",
                                b"androidx/benchmark/", *ACCESSIBILITY_PACKAGES)))


def defined_classes(data):
    if len(data) < 112 or data[:4] != b"dex\n" or data[7:8] != b"\0":
        raise ValueError("Invalid DEX header")
    if unpack_from("<I", data, 40)[0] != 0x12345678:
        raise ValueError("Unsupported DEX byte order")
    nstrings, strings, ntypes, types = unpack_from("<4I", data, 56)
    nclasses, classes = unpack_from("<2I", data, 96)
    for offset, count, size in ((strings, nstrings, 4), (types, ntypes, 4), (classes, nclasses, 32)):
        if offset + count * size > len(data):
            raise ValueError("Truncated DEX table")
    for index in range(nclasses):
        kind = unpack_from("<I", data, classes + index * 32)[0]
        if kind >= ntypes:
            raise ValueError("Invalid DEX class index")
        name = unpack_from("<I", data, types + kind * 4)[0]
        if name >= nstrings:
            raise ValueError("Invalid DEX descriptor index")
        start = unpack_from("<I", data, strings + name * 4)[0]
        # Modified UTF-8 is prefixed by the UTF-16 length as ULEB128.
        for _ in range(5):
            if start >= len(data):
                raise ValueError("Truncated DEX descriptor")
            start += 1
            if data[start - 1] < 128:
                break
        else:
            raise ValueError("Invalid DEX descriptor length")
        end = data.find(b"\0", start)
        if end <= start or data[start:start + 1] != b"L" or data[end - 1:end] != b";":
            raise ValueError("Invalid DEX class descriptor")
        yield data[start + 1:end - 1]


def check_providers(flavor, archive):
    providers = {"foss": b"io/huly/android/DistributorInbox", "play": b"io/huly/android/PlayInbox"}
    expected = {providers[flavor], b"io/huly/android/core/work/InboxReplyReceiver"}
    forbidden = (b"com/google/firebase/", b"com/google/android/gms/") if flavor == "foss" else (
        b"org/unifiedpush/android/",)
    other = providers["play" if flavor == "foss" else "foss"]
    count = 0
    for path in archive.namelist():
        if re.fullmatch(r"classes[0-9]*\.dex", path):
            for name in defined_classes(archive.read(path)):
                if test_only(name):
                    raise ValueError(f"{flavor} test-only code in application {name!r}")
                if name == other or name.startswith(forbidden):
                    raise ValueError(f"{flavor} unexpected notification provider class {name!r}")
                expected.discard(name)
                count += 1
    if expected:
        raise ValueError(f"{flavor} missing notification components {sorted(expected)}")
    print(flavor, count, "DEX class definitions checked for notification provider isolation")
