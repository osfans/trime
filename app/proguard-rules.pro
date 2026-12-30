# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# disable obfuscation
-dontobfuscate

# Keep JNI interface
-keep class com.osfans.trime.core.* { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# ACRA loads the report sender through ServiceLoader; keep it for release builds.
-keep class com.osfans.trime.crashreport.AcraReportSenderFactory { *; }
-keep class com.osfans.trime.crashreport.AcraReportSender { *; }

# Keep Kotlin's generated null checks in release builds: JNI boundaries must
# not receive nulls that the Kotlin signatures promise are non-null.
# (Do not strip kotlin.jvm.internal.Intrinsics checks.)

# Uncomment this to preserve the line number information for
# debugging stack traces.
-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
