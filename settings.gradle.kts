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
        // DBlayer: owner local storage library (Rust core + SQLite + live rows).
        maven { url = uri("https://raw.githubusercontent.com/noma4i/dblayer/maven") }
    }
}

rootProject.name = "venomoose"
