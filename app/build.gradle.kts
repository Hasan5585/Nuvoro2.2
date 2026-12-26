plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "ir.daftarhesab.man"
    compileSdk = 35
    defaultConfig {
        applicationId = "ir.daftarhesab.man"
        minSdk = 23
        targetSdk = 35
        versionCode = 28
        versionName = "2.8.7"
    }

    // Keep Java and Kotlin bytecode targets aligned.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core:1.15.0")
    implementation("com.github.yalantis:ucrop:2.2.10")
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
