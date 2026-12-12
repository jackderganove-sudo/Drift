plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
}

// Release signing comes from the environment (GitHub Actions secrets, see .github/workflows/android.yml).
// Locally: export DRIFT_KEYSTORE=/path/to/drift-release.keystore plus the three passwords/alias.
val keystorePath: String? = System.getenv("DRIFT_KEYSTORE")
val hasReleaseSigning = keystorePath != null && file(keystorePath).isFile

android {
    namespace = "com.jackderganove.drift"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.jackderganove.drift"
        minSdk = 26
        targetSdk = 37
        versionCode = System.getenv("DRIFT_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("DRIFT_VERSION_NAME") ?: "0.1.0"
        buildConfigField("String", "GECKOVIEW_VERSION", "\"${libs.versions.geckoview.get()}\"")
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    // GeckoView ships native code for every ABI (~70 MB each). The Pixel needs arm64-v8a,
    // the emulator x86_64 – one APK per ABI keeps the download small.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
        // Compressed native libraries: the arm64 APK shrinks from ~200 MB to ~95 MB (GeckoView's libxul
        // dominates). Trade-off: Android extracts them on install (~80 MB more on-device storage).
        // Measured 2026-12-12, see CLAUDE.md → Build & CI.
        jniLibs.useLegacyPackaging = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(libs.geckoview)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.datastore.preferences)

    testImplementation(kotlin("test"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
}
