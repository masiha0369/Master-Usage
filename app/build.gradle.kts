plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mastertracker.masterusage"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mastertracker.masterusage"
        minSdk = 21
        targetSdk = 35
        versionCode = 1
        versionName = "phase 1"

        // Bundle all 12 offline locales (en, hi, es, ar RTL, pt, id/in, fr, ru, de, bn, ja, zh-rCN).
        resourceConfigurations += listOf(
            "en", "hi", "es", "ar", "pt", "in",
            "fr", "ru", "de", "bn", "ja", "zh-rCN"
        )
    }
    signingConfigs {
        create("release") {
            val ksFile = file("release.jks")
            if (ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("KEY_STORE_PASSWORD")
                keyAlias = System.getenv("ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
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
        buildConfig = false
        viewBinding = false
        compose = false
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.kotlin_module",
                "kotlin/**",
                "DebugProbesKt.bin"
            )
        }
    }
}

dependencies {
    // Intentionally ZERO third-party dependencies.
    // Pure Kotlin stdlib (injected automatically by Kotlin Gradle Plugin)
    // + native Android Framework APIs only for sub-1 MB APK size and universal GPU safety.
}
