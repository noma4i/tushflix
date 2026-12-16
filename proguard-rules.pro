## ProGuard rules for venomoose

# Keep API interfaces (Retrofit-style annotation parsing)
-keepnames interface pub.kinopub.venomoose.api.** { *; }

# Keep data classes (kotlinx.serialization + Gson fallback)
-keepclassmembers class pub.kinopub.venomoose.model.** {
    <fields>;
}
-keep class pub.kinopub.venomoose.model.** { *; }

# Obfuscation mapping stays readable for crash reports
-optimizationpasses 3
-printmapping obfuscation.map

# Kotlin synthetic methods
-keep class kotlin.Metadata { *; }
-dontwarn org.jetbrains.annotations.**
