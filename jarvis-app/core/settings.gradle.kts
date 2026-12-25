// Stand-alone build for JARVIS's core logic, so it can be tested on any computer
// without the Android SDK. The Android app compiles these same sources directly.
pluginManagement {
    repositories {
        // Google's own copy of Maven Central first: the original turns busy build machines away.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories {
        // Google's own copy of Maven Central first: the original turns busy build machines away.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "jarvis-core"
