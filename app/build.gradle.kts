plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

android {
    namespace = "dev.lantern"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.lantern"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0"
    }
    // A private key kept outside the repository lets new builds install over old ones.
    System.getenv("LANTERN_KEYSTORE")?.takeIf { file(it).length() > 0 }?.let { path ->
        signingConfigs.getByName("debug") {
            storeFile = file(path)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs.useLegacyPackaging = true }
    // Media3 marks much of its API "unstable"; we use it on purpose.
    lint { disable += "UnsafeOptInUsageError" }
}

dependencies {
    implementation(project(":core"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("io.coil-kt:coil-compose:2.7.0")

    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    val torrent = "2.1.0-31"
    implementation("org.libtorrent4j:libtorrent4j:$torrent")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:$torrent")
    implementation("org.libtorrent4j:libtorrent4j-android-arm:$torrent")
    implementation("org.libtorrent4j:libtorrent4j-android-x86_64:$torrent")
}
