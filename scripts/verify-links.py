#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Check the actual merged debug manifests. Supply a host for an opt-in build."""
from pathlib import Path
import sys
from xml.etree import ElementTree as XML

base = Path(__file__).resolve().parents[1] / "android/app/build/intermediates/merged_manifest"
android = "{http://schemas.android.com/apk/res/android}"
expected = sys.argv[1] if len(sys.argv) == 2 else None
for flavor in ("foss", "play"):
    folder = base / f"{flavor}Debug/process{flavor.title()}DebugMainManifest"
    manifest = XML.parse(folder / "AndroidManifest.xml")
    activity, = (a for a in manifest.findall("application/activity")
                 if a.get(android + "name") == "io.huly.android.MainActivity")
    assert activity.get(android + "exported") == "true"
    share_types = {"android.intent.action.SEND": set(), "android.intent.action.SEND_MULTIPLE": set()}
    tile, = (s for s in manifest.findall("application/service")
             if s.get(android + "name") == "io.huly.android.core.work.CaptureTile")
    assert tile.get(android + "permission") == "android.permission.BIND_QUICK_SETTINGS_TILE"
    assert tile.get(android + "exported") == "true"
    assert "android.service.quicksettings.action.QS_TILE" in {
        a.get(android + "name") for a in tile.findall("intent-filter/action")}
    timer, = (s for s in manifest.findall("application/service")
              if s.get(android + "name") == "io.huly.android.core.work.FocusService")
    assert timer.get(android + "exported") == "false"
    assert timer.get(android + "foregroundServiceType") == "specialUse"
    assert any(p.get(android + "name") == "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
               and p.get(android + "value") for p in timer.findall("property"))
    permissions = {p.get(android + "name") for p in manifest.findall("uses-permission")}
    for permission in ("POST_NOTIFICATIONS", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE"):
        assert f"android.permission.{permission}" in permissions
    print(flavor, "private focus timer service, permissions and subtype verified")
    assert activity.get(android + "supportsPictureInPicture") == "true"
    services = {s.get(android + "name"): s for s in manifest.findall("application/service")}
    delivery = "io.huly.android." + ("PlayInbox" if flavor == "play" else "DistributorInbox")
    assert services[delivery].get(android + "exported") == "false"
    if flavor == "foss":
        assert all(not name.startswith(("com.google.firebase.", "com.google.android.gms.")) for name in services)
    reply = manifest.find("application/receiver[@" + android + "name='io.huly.android.core.work.InboxReplyReceiver']")
    assert reply is not None and reply.get(android + "exported") == "false"
    print(flavor, "private notification delivery and inline reply verified")
    call = services["io.huly.android.feature.love.CallService"]
    assert call.get(android + "exported") == "false"
    assert set(call.get(android + "foregroundServiceType").split("|")) == {"phoneCall", "microphone", "camera"}
    capture = services["io.livekit.android.room.track.screencapture.ScreenCaptureService"]
    assert capture.get(android + "exported") == "false"
    assert capture.get(android + "foregroundServiceType") == "mediaProjection"
    telecom = services["androidx.core.telecom.internal.JetpackConnectionService"]
    assert telecom.get(android + "permission") == "android.permission.BIND_TELECOM_CONNECTION_SERVICE"
    for permission in ("MANAGE_OWN_CALLS", "MODIFY_AUDIO_SETTINGS", "RECORD_AUDIO", "CAMERA",
                       "FOREGROUND_SERVICE_PHONE_CALL", "FOREGROUND_SERVICE_CAMERA", "BLUETOOTH_CONNECT",
                       "FOREGROUND_SERVICE_MEDIA_PROJECTION", "FOREGROUND_SERVICE_MICROPHONE"):
        assert f"android.permission.{permission}" in permissions
    print(flavor, "call, projection, protected Telecom integration and PiP verified")
    for key in ("Issue", "Inbox", "Today"):
        receiver, = (r for r in manifest.findall("application/receiver")
                     if r.get(android + "name") == f"io.huly.android.feature.drive.{key}Receiver")
        assert receiver.get(android + "exported") == "false"
        assert "android.appwidget.action.APPWIDGET_UPDATE" in {
            a.get(android + "name") for a in receiver.findall("intent-filter/action")}
        assert any(m.get(android + "name") == "android.appwidget.provider"
                   and m.get(android + "resource") == "@xml/huly_widget" for m in receiver.findall("meta-data"))
    print(flavor, "Quick Capture service and three widget providers verified")
    routes = []
    for intent in activity.findall("intent-filter"):
        actions = {a.get(android + "name") for a in intent.findall("action")}
        for action in actions.intersection(share_types):
            assert "android.intent.category.DEFAULT" in {c.get(android + "name") for c in intent.findall("category")}
            share_types[action].update(d.get(android + "mimeType") for d in intent.findall("data"))
        if not any(a.get(android + "name") == "android.intent.action.VIEW"
                   for a in intent.findall("action")):
            continue
        categories = {c.get(android + "name") for c in intent.findall("category")}
        assert {"android.intent.category.BROWSABLE", "android.intent.category.DEFAULT"} <= categories
        for data in intent.findall("data"):
            routes.append((data.get(android + "scheme"), data.get(android + "host"),
                           intent.get(android + "autoVerify", "false")))
    for action, types in share_types.items():
        assert {"text/*", "image/*", "application/pdf", "audio/*", "video/*"} <= types, (flavor, action, types)
    print(flavor, "single and multiple share filters verified")
    required = [("huly", None, "false")]
    if expected:
        required.append(("https", expected, "true"))
    assert sorted(routes) == sorted(required), (flavor, routes, required)
    print(flavor, "link filters verified", expected or "custom scheme only")
