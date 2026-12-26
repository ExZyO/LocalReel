-keep class androidx.media3.** { *; }
-keep class io.github.anilbeesetti.nextlib.** { *; }
-dontwarn androidx.media3.**
-dontwarn io.github.anilbeesetti.nextlib.**
-keep class com.localreel.app.data.db.** { *; }

-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}

-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**

# libass-android (ass-media)
-keep class io.github.peerless2012.ass.** { *; }
-dontwarn io.github.peerless2012.ass.**
-keepclassmembers class androidx.media3.extractor.mkv.MatroskaExtractor {
    androidx.media3.extractor.ExtractorOutput extractorOutput;
    androidx.media3.common.util.ParsableByteArray subtitleSample;
}

# SMBJ + BouncyCastle + SLF4J
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**

# Rhino (NewPipeExtractor JS) + mbassy (SMBJ) reference desktop JDK classes absent on Android
-dontwarn java.beans.**
-dontwarn javax.el.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.mozilla.javascript.**
-dontwarn net.engio.mbassy.**

# NewPipeExtractor + Innertube protobuf reflection (R8 renames break browseId_ lookup)
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.protobuf.**
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

# Native ARM64 NEON SIMD JNI bridge
-keep class com.localreel.app.feature.search.NativeMediaSearchBridge { *; }
