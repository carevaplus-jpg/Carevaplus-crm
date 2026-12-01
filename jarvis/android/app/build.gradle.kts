plugins {
    id("com.android.application")
    id("com.google.protobuf")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.carevaplus.jarvis"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.carevaplus.jarvis"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "5.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("JARVIS_KEYSTORE") ?: "${System.getProperty("user.home")}/.jarvis-android.keystore")
            storePassword = "jarvis-careva"
            keyAlias = "jarvis"
            keyPassword = "jarvis-careva"
        }
    }

    buildTypes {
        // Native code ships for 64-bit ARM phones only. Debug builds also carry x86_64 (sherpa-onnx
        // only) so they can run on x86_64 test machines; code using a native library must cope with it missing.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            ndk { abiFilters += "arm64-v8a" }
        }
        debug {
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }

    androidResources {
        // The keyword-spotting models and the MediaPipe hand model are read straight from the APK
        // (MediaPipe memory-maps its .task asset), so keep them uncompressed.
        noCompress += listOf("onnx", "task")
    }

    packaging {
        // Compress the .so files inside the APK so the sideloaded download is smaller (they are
        // extracted to disk at install time).
        jniLibs { useLegacyPackaging = true }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:4.36.2" }
    generateProtoTasks {
        all().configureEach {
            builtins {
                create("java") { option("lite") }
            }
        }
    }
}

dependencies {
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("androidx.activity:activity:1.10.1")
    implementation("com.google.mediapipe:tasks-vision:1.2.3")
    implementation("com.google.protobuf:protobuf-javalite:4.36.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
    testImplementation("org.bouncycastle:bcpkix-jdk18on:1.87")
}
