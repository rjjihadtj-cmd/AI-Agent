plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val geminiApiKey = (System.getenv("GEMINI_API_KEY") ?: project.findProperty("GEMINI_API_KEY")?.toString() ?: "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

val defaultBackendUrl = (System.getenv("AETHER_BACKEND_URL") ?: "https://ais-pre-i7v4om5fkm6p3bxh2eaort-217662501627.asia-southeast1.run.app")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.rjjihad.aiassistant"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.rjjihad.aiassistant"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "GEMINI_API_KEY", "\"$geminiApiKey\"")
        buildConfigField("String", "DEFAULT_BACKEND_URL", "\"$defaultBackendUrl\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20231013")
}
