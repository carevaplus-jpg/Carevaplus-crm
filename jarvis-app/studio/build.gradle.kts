// 4.0.0: where JARVIS's characters are made, on a computer: sculpted in code, baked into small files for the
// phone and the TV, and drawn with the app's own drawing code for pictures and films.
//   gradle run --args="bake"            makes ../people/persona/*.jvp
//   gradle run --args="shots /tmp/out"  draws pictures (needs Mesa's software OpenGL ES: libegl1 libgles2 libgl1-mesa-dri)
plugins { kotlin("jvm") version "2.1.21"; application }
repositories { maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() }
dependencies {
    for (m in listOf("lwjgl", "lwjgl-opengles", "lwjgl-egl")) implementation("org.lwjgl:$m:3.3.6")
    for (m in listOf("lwjgl", "lwjgl-opengles")) runtimeOnly("org.lwjgl:$m:3.3.6:natives-linux")
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
sourceSets["main"].kotlin.srcDir("../core/src/main/kotlin/com/jithish/jarvis/persona")
// Where it stands and how it is told so is the apps' business.
sourceSets["main"].kotlin.exclude("Spot.kt")
application { mainClass.set("com.jithish.jarvis.studio.MainKt"); applicationDefaultJvmArgs = listOf("-Xmx6g") }
