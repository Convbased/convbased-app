plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The release workflow sets releaseVersion to the version in the v* tag.
val releaseVersion = providers.gradleProperty("releaseVersion").orNull

// Pack MAJOR.MINOR.PATCH into one integer so newer releases install over older ones.
fun versionCodeOf(version: String): Int {
    val match = requireNotNull(Regex("""(\d+)\.(\d{1,3})\.(\d{1,3})""").matchEntire(version)) {
        "releaseVersion must be MAJOR.MINOR.PATCH with MINOR and PATCH below 1000, got $version"
    }
    val (major, minor, patch) = match.destructured
    return major.toInt() * 1_000_000 + minor.toInt() * 1_000 + patch.toInt()
}

android {
    namespace = "chat.weights.mic"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "chat.weights.mic"
        // AudioPolicy injection (loop-back mix of recorders) needs Android 10.
        minSdk = 29
        targetSdk = 34
        versionCode = releaseVersion?.let { versionCodeOf(it) } ?: 1
        versionName = releaseVersion ?: "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildFeatures {
        compose = true
        aidl = true
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.material3:material3")

    implementation("io.github.kyant0:backdrop:2.0.2")
    implementation("io.github.kyant0:shapes:1.2.1")

    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    implementation("io.github.webrtc-sdk:android:150.7871.10")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
}
