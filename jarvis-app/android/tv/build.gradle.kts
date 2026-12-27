import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// 3.7.0: JARVIS on the TV. A small app of its own: it shows what the phone sends, and passes on what is
// said into the remote. The drawing and the locked link are the phone app's own files, copied in as they are.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.jithish.jarvis.tv"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.jithish.jarvis.tv"
        minSdk = 26
        targetSdk = 36
        versionCode = 26
        versionName = "4.1.0"
    }
    buildTypes { release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    packaging { resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}") } }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

val shared = layout.buildDirectory.dir("shared")
val share = tasks.register<Sync>("share") {
    from("../app/src/main/java") { include(listOf("Theme", "Strokes", "HoloCore", "HoloKit", "CommandDeck", "WallDeck", "PersonaView").map { "com/jithish/jarvis/ui/$it.kt" }) }
    from("../app/src/main/java") { include("com/jithish/jarvis/engine/PhoneLips.kt") }
    from("../../core/src/main/kotlin")
    into(shared)
}
android.sourceSets["main"].kotlin.srcDir(shared.get().asFile)
android.sourceSets["main"].assets.srcDir("../../people")
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach { dependsOn(share) }
tasks.matching { it.name.startsWith("compile") && it.name.endsWith("JavaWithJavac") }.configureEach { dependsOn(share) }
tasks.matching { it.name.contains("Lint", true) || it.name.contains("ArtProfile") || it.name.contains("Sources") }.configureEach { dependsOn(share) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // The core's other parts need these to compile; what the TV doesn't use is left out of the finished app.
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    compileOnly("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    compileOnly("org.apache.commons:commons-compress:1.28.0")
}
