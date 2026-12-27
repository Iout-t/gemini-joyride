import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The speech library and models are too big for git, so the build downloads them
fun fetch(url: String, target: File, sha256: String) {
    if (target.exists()) return
    target.parentFile.mkdirs()
    val part = File(target.path + ".part")
    URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
    val digest = MessageDigest.getInstance("SHA-256")
    part.inputStream().use { input ->
        val chunk = ByteArray(65536)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            digest.update(chunk, 0, n)
        }
    }
    check(digest.digest().joinToString("") { "%02x".format(it) } == sha256) { "Bad download: $url" }
    check(part.renameTo(target)) { "Could not save $target" }
}

val whisperAssets = file("src/main/assets/whisper")
// Files left by the earlier, larger model must not end up in the APK
listOf("encoder.onnx", "decoder.onnx", "tokens.txt", "silero_vad.onnx").forEach { File(whisperAssets, it).delete() }
fetch("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en-q5_1.bin",
    File(whisperAssets, "ggml-tiny.en-q5_1.bin"),
    "c77c5766f1cef09b6b7d47f21b546cbddd4157886b3b5d6d4f709e91e66c7c2b")
fetch("https://raw.githubusercontent.com/ggml-org/whisper.cpp/v1.7.6/models/for-tests-silero-v5.1.2-ggml.bin",
    File(whisperAssets, "ggml-silero-v5.1.2.bin"),
    "29940d98d42b91fbd05ce489f3ecf7c72f0a42f027e4875919a28fb4c04ea2cf")

android {
    namespace = "com.example.geminijoyride"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.geminijoyride"
        minSdk = 33
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += "arm64-v8a" }
        // Without this a debug build compiles Whisper unoptimised and very slow
        externalNativeBuild { cmake { arguments += "-DCMAKE_BUILD_TYPE=Release" } }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}
