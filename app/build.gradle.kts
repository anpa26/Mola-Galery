plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "id.mola.galery"
    compileSdk = 34

    defaultConfig {
        applicationId = "id.mola.galery"
        minSdk = 29
        targetSdk = 34
        versionCode = 13
        versionName = "1.3"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    val keystorePath = System.getenv("KEYSTORE_PATH")
        ?: "${System.getProperty("user.home")}/workspace/mola-release.keystore"
    val keystoreFile = file(keystorePath)
    val hasCustomKeystore = keystoreFile.isFile

    signingConfigs {
        if (hasCustomKeystore) {
            create("release") {
                storeFile = keystoreFile
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "mola123"
                keyAlias = System.getenv("KEY_ALIAS") ?: "mola"
                keyPassword = System.getenv("KEY_PASSWORD") ?: "mola123"
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasCustomKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            if (hasCustomKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    lint {
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        noCompress += listOf("tflite", "onnx")
    }
}

configurations.all {
    resolutionStrategy {
        force(
            "androidx.compose.ui:ui:1.7.5",
            "androidx.compose.ui:ui-android:1.7.5",
            "androidx.compose.ui:ui-graphics:1.7.5",
            "androidx.compose.ui:ui-graphics-android:1.7.5",
            "androidx.compose.ui:ui-text:1.7.5",
            "androidx.compose.ui:ui-text-android:1.7.5",
            "androidx.compose.ui:ui-unit:1.7.5",
            "androidx.compose.ui:ui-unit-android:1.7.5",
            "androidx.compose.ui:ui-util:1.7.5",
            "androidx.compose.ui:ui-util-android:1.7.5",
            "androidx.compose.ui:ui-geometry:1.7.5",
            "androidx.compose.ui:ui-geometry-android:1.7.5",
            "androidx.compose.foundation:foundation:1.7.5",
            "androidx.compose.foundation:foundation-android:1.7.5",
            "androidx.compose.foundation:foundation-layout:1.7.5",
            "androidx.compose.foundation:foundation-layout-android:1.7.5",
            "androidx.compose.runtime:runtime:1.7.5",
            "androidx.compose.runtime:runtime-android:1.7.5",
            "androidx.compose.runtime:runtime-saveable:1.7.5",
            "androidx.compose.runtime:runtime-saveable-android:1.7.5",
            "androidx.compose.animation:animation:1.7.5",
            "androidx.compose.animation:animation-android:1.7.5",
            "androidx.compose.animation:animation-core:1.7.5",
            "androidx.compose.animation:animation-core-android:1.7.5",
            "androidx.compose.material3:material3:1.3.0",
            "androidx.compose.material3:material3-android:1.3.0",
            "androidx.vectordrawable:vectordrawable:1.2.0",
            "androidx.vectordrawable:vectordrawable-animated:1.2.0",
            "org.jetbrains.compose.foundation:foundation:1.7.1",
            "org.jetbrains.compose.foundation:foundation-layout:1.7.1",
            "com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava"
        )
    }
}

dependencies {
    val bomCompose = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(bomCompose)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-video:3.0.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")
    implementation("org.tensorflow:tensorflow-lite-gpu:2.16.1")
    implementation("org.tensorflow:tensorflow-lite-gpu-api:2.16.1")
    implementation("com.google.guava:guava:33.0.0-android") {
        exclude(group = "org.checkerframework", module = "checker-qual")
        exclude(group = "com.google.errorprone", module = "error_prone_annotations")
    }
}
