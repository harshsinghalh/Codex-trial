package io.openworkspace.deviceqa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.*;
import android.graphics.Rect;
import android.os.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.accessibilityservice.AccessibilityServiceInfo;

/** Exercise the public interface only. This package instruments itself, not the target. */
public final class ReleaseJourney extends Instrumentation {
    static final String PKG = "io.openworkspace.android";
    UiAutomation device;
    String job;
    int actions;
    long begin;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        job = args == null ? null : args.getString("job");
        start();
    }

    void report(String note) {
        Bundle b = new Bundle();
        b.putString("step", (SystemClock.elapsedRealtime() - begin) + " ms  " + note);
        sendStatus(1, b);
    }

    AccessibilityNodeInfo match(AccessibilityNodeInfo n, String label) {
        if (n == null) return null;
        if (n.isVisibleToUser() && (label.equals(String.valueOf(n.getText())) ||
                label.equals(String.valueOf(n.getContentDescription())) || ("input".equals(label) && n.isEditable()))) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo found = match(n.getChild(i),label);
            if (found != null) return found;
        }
        return null;
    }

    AccessibilityNodeInfo foreground() {
        AccessibilityNodeInfo n = device.getRootInActiveWindow();
        if (n != null) return n;
        // Rotation and display scaling can invalidate the active window handle.
        for (AccessibilityWindowInfo w : device.getWindows()) {
            if (w.isFocused() && w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) {
                n = w.getRoot();
                if (n != null) return n;
            }
        }
        return null;
    }

    AccessibilityNodeInfo await(String label) {
        long until = SystemClock.elapsedRealtime()+60000;
        String top = "loading";
        do {
            AccessibilityNodeInfo root = foreground();
            if (root != null) {
                top = String.valueOf(root.getPackageName());
                if (PKG.equals(top)) {
                    AccessibilityNodeInfo n = match(root,label);
                    if (n != null) return n;
                }
            }
            if (Build.VERSION.SDK_INT >= 31) device.setServiceInfo(device.getServiceInfo());
            SystemClock.sleep(270);
        } while (SystemClock.elapsedRealtime() < until);
        throw new AssertionError("Missing control " + label + ", foreground package " + top);
    }

    void click(String label) {
        AccessibilityNodeInfo n = await(label);
        while (n != null && !n.isClickable()) n = n.getParent();
        if (n == null || !n.isEnabled() || !n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            throw new AssertionError("Click rejected for " + label);
        }
        actions++;
        SystemClock.sleep(220);
        // On Android 12 a refreshed radio may be selected while its sibling text is
        // still from the preceding tree. Reconnect the service info to discard stale nodes.
        if (Build.VERSION.SDK_INT >= 31) device.setServiceInfo(device.getServiceInfo());
    }

    void check(String label) {
        AccessibilityNodeInfo n = await(label);
        Rect bounds = new Rect();
        n.getBoundsInScreen(bounds);
        if (bounds.isEmpty()) throw new AssertionError("Empty bounds " + label);
        report("PASS " + label + " " + bounds.toShortString());
    }

    void pick(String label) {
        click(label);
        long end = SystemClock.elapsedRealtime()+20000;
        do {
            AccessibilityNodeInfo n = await(label);
            while (n != null) {
                boolean cached = n.isSelected() || n.isChecked();
                // Compose redraws between ACTION_CLICK and the accessibility change event.
                // Require a fresh selected state, even when the cached value was true.
                if (!n.refresh()) break;
                if (n.isSelected() || n.isChecked()) {
                    report("PASS selected " + label + (cached ? "" : " (refreshed)"));
                    return;
                }
                n = n.getParent();
            }
            SystemClock.sleep(210);
        } while (SystemClock.elapsedRealtime()<end);
        throw new AssertionError("Selection missing " + label);
    }

    void studio() {
        click("Settings");
        check("Style studio");
        click("Style studio");
        check("Close studio");
    }

    void style() {
        studio();
        pick("Sakura accent");
        check("Sakura   #FFA9C8");
        click("Bar");
        check("Navigation bar");
        for (String label: new String[]{"Solid","Frosted","Liquid glass","Tall","Compact","Regular"}) pick(label);
        report("PASS three bar styles and three heights");
        click("Effects");
        check("Seasonal effects");
        for (String label: new String[]{"Stars","Snow","Off","Sakura"}) pick(label);
        report("PASS four seasonal options");
        for (String label: new String[]{"Drive","Tasks","Chat","Apps","Home"}) pick(label);
        report("PASS five preview tabs");
        click("Close studio");
        click("Go back");
        check("Settings");
    }

    void personal() {
        for (int i=0; i<4; i++) {
            click("Open personal space");
            check("Choose project file");
            click("Style Studio");
            check("Close studio");
            click("Bar");
            check("Navigation bar");
            pick(new String[]{"Liquid glass", "Solid", "Frosted", "Liquid glass"}[i]);
            // Each new preview starts on Home. Exercise an actual return to it in round four.
            if (i == 3) pick("Tasks");
            pick(new String[]{"Tasks", "Drive", "Calendar", "Home"}[i]);
            click("Effects");
            check("Seasonal effects");
            pick(new String[]{"Snow", "Stars", "Off", "Sakura"}[i]);
            click("Close studio");
            check("Choose project file");
            click("Team sign-in");
            check("Open personal space");
            report("PASS personal space round trip " + (i+1));
        }
    }

    void rejection() {
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"http://127.0.0.1:4999");
        if (!await("input").performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b)) throw new AssertionError("Address input");
        check("http://127.0.0.1:4999");
        click("Check workspace");
        check("Enter an HTTPS workspace address without a path, user name or password.");
    }

    void stress() {
        studio();
        check("Sakura   #FFA9C8");
        report("PASS accent survives process restart");
        for (int i=0; i<8; i++) {
            click("Effects");
            pick(new String[]{"Snow","Sakura","Off","Stars"}[i%4]);
            click("Bar");
            pick(new String[]{"Frosted","Solid","Liquid glass"}[i%3]);
            pick(new String[]{"Compact","Tall","Regular"}[i%3]);
            pick(new String[]{"Drive","Chat","Home","Tasks"}[i%4]);
            click("Style");
            pick(new String[]{"Citron accent","Jade accent","Ocean accent","Sakura accent"}[i%4]);
            report("PASS verified studio cycle " + (i+1));
        }
        click("Reset");
        click("Cancel");
        check("Sakura   #FFA9C8");
        click("Reset");
        click("Restore defaults");
        check("Citron   #EFF47E");
        click("Close studio");
        click("Go back");
        for (int i=0; i<10; i++) {
            click("Toggle dark theme");
            click("Settings");
            await("Style studio");
            click("Go back");
            await("Toggle dark theme");
        }
        report("PASS ten appearance round trips");
    }

    @Override public void onStart() {
        begin = SystemClock.elapsedRealtime();
        Bundle out = new Bundle();
        try {
            device = getUiAutomation();
            if (device == null) throw new AssertionError("UiAutomation unavailable");
            AccessibilityServiceInfo info = device.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            device.setServiceInfo(info);
            check("Settings");
            if ("style".equals(job)) style();
            else if ("personal".equals(job)) personal();
            else if ("stress".equals(job)) stress();
            else if ("rejection".equals(job)) rejection();
            else if ("adaptive".equals(job)) {
                studio();
                click("Effects");
                check("Effects");
                click("Bar");
                check("Bar");
                click("Close studio");
                click("Go back");
                check("Settings");
            } else throw new AssertionError("Unknown job");
            out.putString("result","PASS " + job + " actions=" + actions);
            finish(Activity.RESULT_OK,out);
        } catch (Throwable e) {
            out.putString("failure",e.getClass().getName()+" "+e.getMessage());
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
