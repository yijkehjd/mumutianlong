plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mumutianlong.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mumutianlong.assistant"
        minSdk = 26
        targetSdk = 32
        versionCode = 16
        versionName = "7.0.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
}
