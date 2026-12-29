-keep class io.huly.android.nativebridge.** { *; }
-keep class io.huly.android.core.enginebridge.AndroidTrust { *; }
-keep class **.rustls.** { *; }
# The Android AAR also contains a desktop window adapter. Keep the JNA
# dispatch ABI and conversion callbacks while allowing R8 to remove that adapter.
-keep class !com.sun.jna.Native,!com.sun.jna.Native$AWT,com.sun.jna.** { *; }
-keep,allowshrinking class com.sun.jna.Native { *; }
-keep class com.sun.jna.Native {
    <fields>;
    private <methods>;
    *** getBytes(...);
    *** toString(...);
    *** toCharArray(...);
    *** getNativeSize(...);
}
-checkdiscard class com.sun.jna.Native$AWT
-keep class * implements com.sun.jna.Library { *; }
-keep class * extends com.sun.jna.Structure { *; }
