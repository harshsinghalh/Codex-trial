# LiveKit 2.32.0. Keep its Java/native entry points and the reflection contracts
# for JSON, protobuf, SDP and UniFFI. rules.pro provides Android JNA retention.
-keepattributes *Annotation*,InnerClasses,EnclosingMethod
-keep class livekit.org.webrtc.PeerConnectionFactory { *; }
-keepclasseswithmembernames,includedescriptorclasses class livekit.org.webrtc.** { native <methods>; }
-keepclasseswithmembers,includedescriptorclasses class * { @livekit.**.CalledByNative <methods>; }
-keepclasseswithmembers,includedescriptorclasses class * { @livekit.**.CalledByNativeUnchecked <methods>; }
-keep class android.gov.nist.javax.sdp.parser.** { *; }
-keepclassmembers class ** extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class io.livekit.android.**$$serializer { *; }
-keepclasseswithmembers class io.livekit.android.**,kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# A wildcard on subclasses of com.sun.jna.* also matches Native through
# the Version interface, retaining its desktop window accessors.
-keep class io.livekit.ffi.** { *; }
-keep class uniffi.livekit_** { *; }
-keep class * implements com.sun.jna.Callback { *; }
