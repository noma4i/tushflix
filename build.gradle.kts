import java.util.Properties

plugins {
    id("com.android.application") version "9.5.3"
    kotlin("plugin.serialization") version "2.4.21"
}

// Local secrets (gitignored). Template: secrets.properties.example.
val secretsProperties = Properties()
val secretsFile = rootProject.file("secrets.properties")
if (secretsFile.exists()) {
    secretsFile.inputStream().use { secretsProperties.load(it) }
}

// Local signing config (gitignored). Optional: release build stays unsigned without it.
val keystoreProperties = Properties()
val keystoreFile = rootProject.file("keystore.properties")
if (keystoreFile.exists()) {
    keystoreFile.inputStream().use { keystoreProperties.load(it) }
}

android {
    namespace = "pub.tushflix"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "pub.tushflix"
        // DBlayer needs lifecycle 2.11 (minSdk 23). TV-only app: BRAVIA is API 31, old projectors are API 23.
        minSdk = 23
        targetSdk = 31
        // versionCode = major * 10000 + minor * 100 + patch
        versionCode = 10303
        versionName = "1.3.3"

        buildConfigField(
            "String",
            "OAUTH_CLIENT_SECRET",
            "\"${secretsProperties.getProperty("oauth.client.secret", "")}\""
        )

        // Native libraries of MediaLayer and DBlayer: BRAVIA VH1 userspace is armeabi-v7a only, emulator is arm64.
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    lint {
        // Sideloaded to Android TV (BRAVIA = API 31), not published on Google Play.
        disable += "ExpiredTargetSdkVersion"
    }

    compileOptions {
        // Java 8 classes that Android 6 does not have, also for library code (spec A1).
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

// AGP 9 has built-in Kotlin support; jvmTarget via the kotlin extension.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")

    // Android TV (Leanback)
    implementation("androidx.leanback:leanback:1.0.0")

    // Core + AppCompat + Material (themes, AppCompatActivity, SearchView)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // Activity + Fragment + lifecycle
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")

    // RecyclerView (Leanback lists)
    implementation("androidx.recyclerview:recyclerview:1.4.0")

    // Image loading (posters)
    implementation("io.coil-kt:coil:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:5.5.0")
    implementation("com.squareup.okhttp3:okhttp-sse:5.5.0")
    implementation("com.squareup.okhttp3:okhttp-tls:5.5.0")

    // Media3 ExoPlayer + UI (HLS module: .m3u8 playback)
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    // Brand loader animation in the player (res/raw/tushflix_loading.json)
    implementation("com.airbnb.android:lottie:6.7.1")

    // MediaLayer: owner media library for images and video streaming.
    // minSdk 33 vs target TV API 31: owner chose force install 2026-12-19
    // (tools:overrideLibrary in AndroidManifest.xml). Runtime risk accepted.
    implementation("com.noma4i:medialayer:3.80.1")

    // DBlayer: owner local storage library (SQLite, live rows, local-first).
    // Local storage works from API 23; only its uploads, unused here, need API 33.
    implementation("com.noma4i:dblayer:6.63.0")
    // Generated models carry @Immutable from Compose runtime annotations.
    implementation("androidx.compose.runtime:runtime:1.7.6")

    // Ktor client + kotlinx.serialization
    implementation("io.ktor:ktor-client-okhttp:3.0.3")
    implementation("io.ktor:ktor-client-content-negotiation:3.0.3")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.0.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Android TV home screen: Watch Next and preview channel, periodic sync
    implementation("androidx.tvprovider:tvprovider:1.0.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // QR of the phone remote (encoder; the tests use its reader).
    implementation("com.google.zxing:core:3.6.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
