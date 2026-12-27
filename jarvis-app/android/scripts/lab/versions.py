"""Prints the newest stable version of each library JARVIS is built from, as the libraries' own servers give it."""
import re, urllib.request
G = "https://dl.google.com/dl/android/maven2/"; C = "https://repo1.maven.org/maven2/"
want = [(G, "com.android.application:com.android.application.gradle.plugin"), (C, "org.jetbrains.kotlin:kotlin-gradle-plugin"), (G, "androidx.compose:compose-bom"), (G, "androidx.activity:activity-compose"),
        (G, "androidx.core:core-ktx"), (G, "androidx.lifecycle:lifecycle-runtime-compose"), (C, "org.jetbrains.kotlinx:kotlinx-coroutines-android"), (C, "org.jetbrains.kotlinx:kotlinx-serialization-json"),
        (C, "com.squareup.okhttp3:okhttp"), (C, "com.microsoft.onnxruntime:onnxruntime-android"), (C, "org.apache.commons:commons-compress"), (G, "androidx.camera:camera-core"), (C, "dev.rikka.shizuku:api"),
        (G, "com.google.mediapipe:tasks-vision"), (G, "androidx.profileinstaller:profileinstaller"), (G, "androidx.tv:tv-material"), (C, "org.junit.jupiter:junit-jupiter")]
for base, name in want:
    g, a = name.split(":")
    try:
        x = urllib.request.urlopen(f"{base}{g.replace('.', '/')}/{a}/maven-metadata.xml", timeout=20).read().decode()
        v = [v for v in re.findall(r"<version>([^<]+)</version>", x) if not re.search(r"alpha|beta|rc|dev|eap|snapshot|-M\d|202\d{5,}", v, re.I)]
        v.sort(key=lambda s: [int(n) for n in re.findall(r"\d+", s)][:4]); print(f"{name} {' '.join(v[-6:])}")
    except Exception as e: print(f"{name} ? {e}")
try: print("gradle", re.search(r'"version"\s*:\s*"([^"]+)"', urllib.request.urlopen("https://services.gradle.org/versions/current", timeout=20).read().decode()).group(1))
except Exception as e: print("gradle ?", e)
