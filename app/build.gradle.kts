plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

val picoEmulator = providers.gradleProperty("picoEmulator").orNull == "true"

android {
    namespace = "ink.tooru.bicobico"
    compileSdk = 35
    packaging {
        dex { useLegacyPackaging = true }
        jniLibs {
            useLegacyPackaging = true
            // ZipDepth uses the B3110's HTP V81 backend, never the QNN GPU backend.
            excludes += "**/libQnnGpu.so"
            excludes += "**/libQnnDsp*.so"
            for (version in listOf(68, 69, 73, 75, 79, 85)) {
                excludes += "**/libQnnHtpV${version}*.so"
            }
        }
    }

    defaultConfig {
        applicationId = "ink.tooru.bicobico"
        minSdk = 35
        targetSdk = 35
        versionCode = 20
        versionName = "1.2.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += if (picoEmulator) "x86_64" else "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    if (picoEmulator) {
        implementation("com.microsoft.onnxruntime:onnxruntime-android:1.30.0")
    } else {
        implementation(files("libs/onnxruntime-zipdepth-1.30.0.aar"))
    }
    implementation("com.qualcomm.qti:onnxruntime-android-qnn:2.9.0") {
        exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    }
    implementation("com.qualcomm.qti:qnn-runtime:2.53.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    testImplementation("org.json:json:20240303")
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
