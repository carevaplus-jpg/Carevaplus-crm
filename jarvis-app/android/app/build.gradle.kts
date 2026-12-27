import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.jithish.jarvis"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.jithish.jarvis"
        minSdk = 28 // Android 9+: MediaPipe 1.5 needs it
        targetSdk = 36
        // -Pjarvis.testCode=99 makes the "newer version" that the emulator test updates to.
        versionCode = (project.findProperty("jarvis.testCode") as String?)?.toInt() ?: 26
        versionName = (project.findProperty("jarvis.testName") as String?) ?: "4.1.0"
        // Almost every phone sold since 2019 is 64-bit ARM; one ABI keeps the APK small.
        // The emulator test build adds x86_64 with -Pjarvis.allAbis=true.
        ndk {
            abiFilters += if (project.hasProperty("jarvis.allAbis")) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a")
        }
    }

    // The offline brain (llama.cpp) is built from source; the workflow checks it out into third_party/.
    ndkVersion = (project.findProperty("jarvis.ndk") as String?) ?: "27.2.12479018"
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    defaultConfig {
        externalNativeBuild { cmake { arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_shared") + if (project.hasProperty("jarvis.ccache")) listOf("-DCMAKE_C_COMPILER_LAUNCHER=ccache", "-DCMAKE_CXX_COMPILER_LAUNCHER=ccache") else emptyList() } }
    }

    buildTypes {
        release {
            // Signed outside the build with the owner's JARVIS key, so updates install over each other.
            // 3.2.0: unused library code is left out and the rest made quicker; see proguard-rules.pro.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true; aidl = true }

    // The core logic lives in ../../core so it can be tested on any computer.
    sourceSets["main"].kotlin.srcDir("../../core/src/main/kotlin")
    // 4.0.0: the characters, sculpted in ../../studio.
    sourceSets["main"].assets.srcDir("../../people")
    // 0.4.0: the neural voices' native code, fetched and prepared by scripts/fetch-sherpa.sh.
    sourceSets["main"].jniLibs.srcDir("sherpa/jni")

    packaging {
        // Native libraries stay compressed, so the APK can be signed outside Android's tools.
        jniLibs { useLegacyPackaging = true }
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/previous-compilation-data.bin") }
    }

    androidResources { noCompress += listOf("onnx", "task") }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

if (!file("sherpa/sherpa-onnx.jar").exists()) {
    throw GradleException("Run android/scripts/fetch-sherpa.sh first: it fetches the neural voice library.")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    // 0.7.0: the hand-movement watch runs the camera from a service.
    implementation("androidx.lifecycle:lifecycle-service:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    // Stays at 1.28: from 1.29 on the library reports how it is used to its maker, and nothing here does that.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    // 0.4.0: neural voices on the phone (sherpa-onnx), and unpacking their downloads.
    implementation(files("sherpa/sherpa-onnx.jar"))
    implementation("org.apache.commons:commons-compress:1.28.0")
    // 0.2.0: camera, hand gestures and eye control.
    val camerax = "1.7.0"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    // 3.7.0: the helper that lets the front desk hear and speak on a call (MIT licence).
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("com.google.mediapipe:tasks-vision:${(project.findProperty("jarvis.mediapipe") as String?) ?: "1.5.0"}")
}
