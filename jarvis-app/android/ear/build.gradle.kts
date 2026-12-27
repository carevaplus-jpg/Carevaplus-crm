// A stand-in for the phone's speech recognizer, for timing only: it's never part of JARVIS and is built only with -Pjarvis.ear.
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.jithish.ear"; compileSdk = 35
    defaultConfig { applicationId = "com.jithish.ear"; minSdk = 28; targetSdk = 35; versionCode = 1; versionName = "1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
