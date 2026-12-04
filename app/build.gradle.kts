plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.jondude.esp32projectmaker"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.jondude.esp32projectmaker"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.6.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // One permanent key for debug AND release builds: CI debug keys change every run, and Android rejects an update
    // signed with a different key (the in-app updater needs every release to share this one). Sideloaded app, so the
    // key is committed on purpose.
    signingConfigs {
        create("esp32projectmaker") {
            storeFile = rootProject.file("keystore/esp32projectmaker.jks")
            storePassword = "esp32projectmaker"
            keyAlias = "esp32projectmaker"
            keyPassword = "esp32projectmaker"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("esp32projectmaker")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("esp32projectmaker")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // Native MicroPython (see docs/NATIVE-ATTEMPT.md). ndk-build ships with the NDK; cmake is not needed.
    externalNativeBuild {
        ndkBuild { path = file("src/main/cpp/Android.mk") }
    }
    testOptions {
        unitTests.all {
            // Optional end-to-end host build of the same C sources (app/src/main/cpp/tools/build-host.sh).
            it.systemProperty("mp.host.lib", System.getenv("MP_HOST_LIB") ?: "${System.getenv("HOME") ?: System.getProperty("user.home")}/workspace/tooling/mp-android/host/libmicropython_bench.so")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
}
