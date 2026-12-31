plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.pichu124.gnavigator"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.pichu124.gnavigator"
        minSdk = 29
        targetSdk = 36
        versionCode = 35
        versionName = "0.8.10"
    }

    // Dữ liệu đường thật tốn vài trăm MB khi nhiều tuyến được tính cùng lúc.
    testOptions { unitTests.all { it.maxHeapSize = "2g" } }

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
    testImplementation("junit:junit:4.13.2")
}
