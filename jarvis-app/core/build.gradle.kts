plugins {
    kotlin("jvm") version "2.1.21"
    kotlin("plugin.serialization") version "2.1.21"
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // On the phone the app brings onnxruntime-android; here the desktop build runs the tests.
    compileOnly("com.microsoft.onnxruntime:onnxruntime:1.20.0")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.20.0")
}

tasks.test {
    useJUnitPlatform(); maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    systemProperty("oww.models", rootDir.resolve("../android/app/src/main/assets/wakeword").absolutePath)
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// 3.7.0: a stand-in phone for trying the TV app: gradle wallDriver --args="host:port code file"
tasks.register<JavaExec>("wallDriver") { classpath = sourceSets["test"].runtimeClasspath; mainClass.set("com.jithish.jarvis.core.WallDriverKt") }
