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

val releases = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
val whisperAssets = file("src/main/assets/whisper")
fetch("$releases/v1.12.28/sherpa-onnx-1.12.28.aar", file("libs/sherpa-onnx.aar"),
    "b948066872e698f2e37e3c936c303426e12c5b7f9280e24f18767ed2efa08f8a")
val sileroVad = File(whisperAssets, "silero_vad.onnx")
fetch("$releases/asr-models/silero_vad.onnx", sileroVad,
    "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6")
val whisperAssetsReady = File(whisperAssets, "encoder.onnx").exists() &&
    File(whisperAssets, "decoder.onnx").exists() &&
    File(whisperAssets, "tokens.txt").exists() &&
    sileroVad.exists()
if (!whisperAssetsReady) {
    val archive = file("downloads/whisper-base.en.tar.bz2")
    fetch("$releases/asr-models/sherpa-onnx-whisper-base.en.tar.bz2", archive,
        "475bc7052ce299c007f6d5d5407ba8601f819a2867f6eecee510ed17df581542")
    val unpacked = file("downloads/unpacked")
    copy {
        from(tarTree(resources.bzip2(archive)))
        into(unpacked)
    }
    val model = File(unpacked, "sherpa-onnx-whisper-base.en")
    File(model, "base.en-encoder.int8.onnx").copyTo(File(whisperAssets, "encoder.onnx"), true)
    File(model, "base.en-decoder.int8.onnx").copyTo(File(whisperAssets, "decoder.onnx"), true)
    File(model, "base.en-tokens.txt").copyTo(File(whisperAssets, "tokens.txt"), true)
}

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
    }

    androidResources {
        noCompress += "onnx"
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
    implementation(files("libs/sherpa-onnx.aar"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}
