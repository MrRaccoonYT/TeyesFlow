plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "ru.teyesflow"
    compileSdk = 34

    defaultConfig {
        applicationId = "ru.teyesflow"
        minSdk = 26
        targetSdk = 33
        versionCode = 2
        versionName = "2.0"
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
