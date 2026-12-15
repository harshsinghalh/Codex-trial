package dev.baresakuga.nativechrome;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;
import org.chromium.chrome.browser.appearance.settings.AppearanceSettingsFragment;

/** Runtime material choice is independent of Bare's existing system/light/dark setting. */
public final class SakugaStyle {
    private static final String FILE = "bare_sakuga_appearance_v1";
    private static final String KEY = "material";
    private static final String ROW = "bare_sakuga_ui_style";
    private static boolean loaded;
    private static boolean glass;
    private SakugaStyle() {}

    public static boolean isGlass(Context context) {
        if (!loaded) {
            glass = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE)
                    .getBoolean(KEY, false);
            loaded = true;
        }
        return glass;
    }

    public static void setGlass(Context context, boolean value) {
        if (isGlass(context) == value) return;
        glass = value;
        SharedPreferences p = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        p.edit().putBoolean(KEY, value).apply();
        ChromeMotion.invalidateStyle();
    }

    public static String label(Context context) {
        return isGlass(context) ? "Liquid Glass Sakuga" : "Original Sakuga";
    }

    /** Called after the original pinned AppearanceSettingsFragment creates its preferences.
     * These method names are checked against the actual pinned DEX before the graft is emitted.
     * Stub classes used at javac time are NOT shipped in the resulting APK.
     */
    public static void install(AppearanceSettingsFragment fragment) {
        try {
            Context c = fragment.F0();
            PreferenceScreen screen = fragment.K1();
            if (c == null || screen == null || screen.Y(ROW) != null) return;
            StylePreference row = new StylePreference(c);
            row.I(ROW);
            row.J(-100);
            row.R("UI style");
            row.O(label(c) + " · Light and dark follow your existing theme");
            screen.X(row);
            if(screen.Y("bare_sakuga_motion_library")==null){
                LibraryPreference library=new LibraryPreference(c);
                library.I("bare_sakuga_motion_library");
                library.J(-99);
                library.R("Sakuga motion library");
                library.O("30 original interactive component previews · offline");
                screen.X(library);
            }
        } catch (RuntimeException | LinkageError e) {
            // A preference problem should never prevent the original settings from opening.
            Log.e("BareSakuga", "Unable to install pinned appearance preference", e);
        }
    }

    private static final class LibraryPreference extends Preference {
        private final Context themedContext;
        LibraryPreference(Context c){super(c,null);themedContext=c;}
        @Override public void u(){SakugaLibrary.show(themedContext);}
    }

    private static final class StylePreference extends Preference {
        private final Context themedContext;
        StylePreference(Context c) {
            super(c, null);
            themedContext = c;
        }
        @Override public void u() {
            StylePicker.show(themedContext, new Runnable() {
                @Override public void run() {
                    O(label(themedContext) + " · Light and dark follow your existing theme");
                }
            });
        }
    }
}
