// Bài thử 5: app riêng ghi thông báo dẫn đường của Google Maps ra JSONL.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.pichu124.gnavigator.notiflog"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.pichu124.gnavigator.notiflog"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "0.1.2"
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
    testImplementation("junit:junit:4.13.2")
}
