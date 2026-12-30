# Keep source file names and line numbers for readable crash diagnostics
-keepattributes SourceFile,LineNumberTable

# App entry points, data models, and BuildConfig
-keep class com.stalkerott.firetv.MainActivity { *; }
-keep class com.stalkerott.firetv.PlayerActivity { *; }
-keep class com.stalkerott.firetv.model.** { *; }
-keep class com.stalkerott.firetv.BuildConfig { *; }

# AndroidX Media3 / ExoPlayer (HLS, DASH, MPEG-TS, OkHttpDataSource)
-keep class androidx.media3.** { *; }
-keep class androidx.media3.datasource.okhttp.OkHttpDataSource** { *; }
-dontwarn androidx.media3.**

# OkHttp / Okio optional platform TLS providers and annotations
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Coil image loading + AndroidSVG (reflection-heavy SVG enum/CSS parser)
-keep class coil.** { *; }
-keep class com.caverock.androidsvg.** { *; }
-dontwarn coil.**
-dontwarn com.caverock.androidsvg.**

# Kotlin Coroutines & Compose
-dontwarn kotlinx.coroutines.**
