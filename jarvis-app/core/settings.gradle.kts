// Stand-alone build for JARVIS's core logic, so it can be tested on any computer
// without the Android SDK. The Android app compiles these same sources directly.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories { mavenCentral() }
}
rootProject.name = "jarvis-core"
