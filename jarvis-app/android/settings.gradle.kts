pluginManagement {
    repositories {
        google()
        // Google's own copy of Maven Central first: the original turns busy build machines away.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google's own copy of Maven Central first: the original turns busy build machines away.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "jarvis"
include(":app", ":tv")
// A stand-in recognizer for the timing tests; never part of a release.
if (providers.gradleProperty("jarvis.ear").isPresent) include(":ear")
