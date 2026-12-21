// Bài thử 1: đo trao đổi thông điệp điện thoại ↔ đồng hồ qua Connect IQ Mobile SDK.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.pichu124.gnavigator.linktest"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.pichu124.gnavigator.linktest"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("com.garmin.connectiq:ciq-companion-app-sdk:2.4.0@aar")
}
