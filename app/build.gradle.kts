plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // No org.jetbrains.kotlin.android: AGP 9+ has Kotlin built in.
}

// Version comes from the CI build (see .github/workflows/build.yml).
// versionCode must always go up, so it is the GitHub Actions run number.
val ciVersionCode = (System.getenv("XOLO_VERSION_CODE") ?: "1").toInt()
val ciVersionName = System.getenv("XOLO_VERSION_NAME") ?: "0.0.0-local"
val keystorePath: String? = System.getenv("XOLO_KEYSTORE_PATH")

android {
    namespace = "app.xolo"
    compileSdk {
        // Compose 1.13 needs Android API 37.1 or newer to compile against.
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // NEVER change applicationId: a new id = a different app (memory would not carry over).
        applicationId = "app.xolo"
        minSdk = 31
        targetSdk = 37
        versionCode = ciVersionCode
        versionName = ciVersionName
        // 64-bit ARM only: every phone strong enough for an on-device LLM is arm64.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        create("release") {
            // Filled from GitHub Actions secrets. The key file never lives in the repo.
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("XOLO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("XOLO_KEY_ALIAS")
                keyPassword = System.getenv("XOLO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // Security floors for libraries that other libraries bring into the app (Dependabot alerts).
    // Gradle picks at least these versions; nothing in Xolo uses them directly.
    constraints {
        implementation("com.google.guava:guava:33.7.2-android") {
            because("GHSA-xxph-c9ww-hj94: memory blow-up when deserializing CompactHashMap/Set")
        }
        implementation("org.apache.commons:commons-lang3:3.18.0") {
            because("GHSA-j288-q9x7-2f5v: uncontrolled recursion on long inputs")
        }
    }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service) // Phase 6: background service (LifecycleService)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.litertlm.android)
    // sherpa-onnx speech (wake word, VAD, speech-to-text, voice). The official AAR from the
    // GitHub release is downloaded and checksum-verified by CI (see build.yml), not stored in git.
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    implementation(libs.commons.compress) // unpacks .tar.bz2 model archives on the phone
    // Phase 4: seeing your face (front camera, low resolution, a few frames per second).
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.mlkit.face.detection)

    testImplementation(libs.junit)
}
