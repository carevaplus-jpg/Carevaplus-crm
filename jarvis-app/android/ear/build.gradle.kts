// A stand-in for the phone's speech recognizer, for timing only: it's never part of JARVIS and is built only with -Pjarvis.ear.
plugins { id("com.android.application") }
android {
    namespace = "com.jithish.ear"; compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { applicationId = "com.jithish.ear"; minSdk = 28; targetSdk = 36; versionCode = 1; versionName = "1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
