package io.openworkspace.renderqa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.ByteArrayOutputStream;

/** Standalone companion for the signed-out debug client on a clean, disposable emulator. */
public final class ReleaseJourney extends Instrumentation {
    static final String DEBUG_APP = "io.openworkspace.android.debug";
    UiAutomation device;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    AccessibilityNodeInfo find(AccessibilityNodeInfo n, String label) {
        if (n == null) return null;
        if (n.isVisibleToUser() && (label.contentEquals(String.valueOf(n.getText())) ||
                label.contentEquals(String.valueOf(n.getContentDescription())))) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo found = find(n.getChild(i), label);
            if (found != null) return found;
        }
        return null;
    }

    AccessibilityNodeInfo expect(String label) {
        long end = SystemClock.elapsedRealtime() + 60000;
        do {
            AccessibilityNodeInfo n = device.getRootInActiveWindow();
            if (n != null && DEBUG_APP.equals(String.valueOf(n.getPackageName()))) {
                AccessibilityNodeInfo target = find(n, label);
                if (target != null) return target;
            }
            device.setServiceInfo(device.getServiceInfo());
            SystemClock.sleep(300);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing debug control " + label);
    }

    void step(String name, String message) {
        Bundle b = new Bundle();
        b.putString(name, message);
        sendStatus(1, b);
    }

    void click(String label) {
        AccessibilityNodeInfo n = expect(label);
        while (n != null && !n.isClickable()) n = n.getParent();
        if (n == null || !n.isEnabled() || !n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            throw new AssertionError("Could not click " + label);
        }
        step("action", label);
        SystemClock.sleep(640);
        device.setServiceInfo(device.getServiceInfo());
    }

    void capture(String name, String label) {
        expect(label);
        SystemClock.sleep(1900);
        expect("Close studio");
        Bitmap image = device.takeScreenshot();
        if (image == null) throw new AssertionError("Capture unavailable");
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        if (!image.compress(Bitmap.CompressFormat.PNG, 100, buffer)) throw new AssertionError("Encoding failed");
        image.recycle();
        String content = Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP);
        for (int offset = 0; offset < content.length(); offset += 3072) {
            step("png", name + " " + content.substring(offset, Math.min(content.length(), offset + 3072)));
        }
        step("saved", name);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            device = getUiAutomation();
            expect("Check workspace");
            click("Settings");
            click("Style studio");
            click("Sakura accent");
            expect("Sakura   #FFA9C8");
            click("Bar");
            expect("Navigation bar");
            click("Chat");
            capture("liquid", "Liquid glass");
            click("Solid");
            capture("opaque", "Solid");
            click("Liquid glass");
            click("Effects");
            capture("season", "Seasonal effects");
            result.putString("result", "PASS debug previews");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("failure", error.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
