plugins {
    id("com.android.application")
}

android {
    namespace = "com.carevaplus.jarvis"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.carevaplus.jarvis"
        minSdk = 26
        targetSdk = 34
        versionCode = 5
        versionName = "5.0"
        ndk { abiFilters += "arm64-v8a" }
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
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("androidx.activity:activity:1.10.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
}
