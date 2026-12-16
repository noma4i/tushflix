pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        // MediaLayer: owner media library (Rust core + Kotlin bindings).
        maven { url = uri("https://raw.githubusercontent.com/noma4i/medialayer/maven") }
    }
}

rootProject.name = "venomoose"
