## ProGuard rules for tushflix

# Keep API interfaces (Retrofit-style annotation parsing)
-keepnames interface pub.tushflix.api.** { *; }

# Keep data classes (kotlinx.serialization + Gson fallback)
-keepclassmembers class pub.tushflix.model.** {
    <fields>;
}
-keep class pub.tushflix.model.** { *; }

# Obfuscation mapping stays readable for crash reports
-optimizationpasses 3
-printmapping obfuscation.map

# Kotlin synthetic methods
-keep class kotlin.Metadata { *; }
-dontwarn org.jetbrains.annotations.**
