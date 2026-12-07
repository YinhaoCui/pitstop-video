# Release builds shrink unused code but keep every name: this is free software, and readable names keep
# the error log (Settings -> Updates & about) and crash traces useful. R8 still renumbers lines: the
# release workflow keeps mapping.txt next to the APK to look them up.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*,InnerClasses,EnclosingMethod

# NewPipeExtractor finds its services and runs YouTube's player script through Rhino by reflection.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**

# Shizuku binds its service across processes (Mirror Video's on-phone update).
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

# Media3 loads its optional modules (HLS, DASH) by class name.
-keep class androidx.media3.exoplayer.hls.HlsMediaSource$Factory { *; }
-keep class androidx.media3.exoplayer.dash.DashMediaSource$Factory { *; }
